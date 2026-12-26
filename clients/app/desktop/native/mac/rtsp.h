// rtsp.h — картинка для монітора PTZ-пульта: H.264 по RTSP з помічника захоплення (08.12.2026).
//
// Чому окремо від NDI: екран пульта (Fomako KC608 Pro) декодує лише H.264/H.265 — потік RTSP чи NDI HX (керівництво V1.3:
// «Decoding H264/H265», протоколи «… NDI HX»). Наш сплиттер віддає повний NDI (SpeedHQ), його пульт не покаже. Тому з тих самих
// кадрів, що йдуть у NDI, робимо ще й невеликий потік H.264 і роздаємо його як звичайну IP-камеру: пульт додає камеру
// (VISCA IP — керування, RTSP — картинка) і бачить кадр на своєму екрані.
//
// Що тут є:
//   * кодер: VideoToolbox, H.264 Main, 1280×720 (екран пульта — 1280×720; інше співвідношення сторін — чорні поля),
//     до 30 к/с, ≈3 Мбіт/с, без B-кадрів, ключовий кадр раз на 2 с і за першим PLAY нового глядача. Кодер — апаратний
//     (медіа-рушій чи відеокарта; рішення 08.12.2026), а якщо він не відкрився, не дав SPS/PPS за 3 с чи завис під час
//     роботи, — програмний Apple (запасний шлях). BMPCC_RTSP_ENC=sw|hw лишає один з двох (для перевірок).
//   * сервер RTSP/1.0: OPTIONS, DESCRIBE, SETUP (RTP/AVP по UDP і RTP/AVP/TCP з перемеженням), PLAY, PAUSE, TEARDOWN,
//     GET_PARAMETER; будь-який шлях в адресі (rtsp://адреса:порт/live) дає той самий потік; без пароля (лише локальна мережа,
//     вмикається вручну). RTP: пакетизація RFC 6184 (одиничні NAL і FU-A, packetization-mode=1), SPS/PPS у SDP й перед
//     кожним ключовим кадром.
//   * економія: поки ніхто не дивиться, кадри не копіюються й не кодуються (wantsFrame() — false).
//
// Потоки: приймач з'єднань; по потоку на кожного клієнта RTSP; кодування (кадр → NV12 → H.264); відправка RTP. Кадр з
// захоплення лише копіюється в одну комірку (feed) — захоплення й NDI не чекають.
#pragma once
#include <Accelerate/Accelerate.h>
#include <CoreFoundation/CoreFoundation.h>
#include <CoreMedia/CoreMedia.h>
#include <CoreVideo/CoreVideo.h>
#include <VideoToolbox/VideoToolbox.h>
#include <arpa/inet.h>
#include <fcntl.h>
#include <netinet/in.h>
#include <netinet/tcp.h>
#include <poll.h>
#include <pthread.h>
#include <pthread/qos.h>
#include <sys/time.h>
#include <sys/socket.h>
#include <unistd.h>
#include <algorithm>
#include <atomic>
#include <chrono>
#include <condition_variable>
#include <cstdint>
#include <cstdio>
#include <cstdlib>
#include <cstring>
#include <deque>
#include <functional>
#include <memory>
#include <mutex>
#include <string>
#include <thread>
#include <vector>

class RtspServer {
public:
    enum Pix { UYVY, BGRA, NV12 };                             // 8-бітний YUV карти DeckLink, BGRA/BGRX і готовий NV12 W×H від відеокарти (chain.h)
    static const int W = 1280, H = 720;                        // що бачить пульт
    static const int SLOT_MS = 33;                             // не частіше ≈30 кадрів на секунду

    /** Кількість глядачів (клієнтів, що зараз грають) змінилась, або сталась помилка (непорожній error). Викликається з потоків сервера. */
    std::function<void(int viewers, const std::string& error)> onState;

    ~RtspServer() { stop(); }

    /** Запустити: кодер (з прогрівом: з нього беремо SPS/PPS для SDP) і слухач порту. false — err = "encoder" чи "bind". */
    bool start(int p, std::string& err) {
        std::lock_guard<std::mutex> g(life);
        if (on) return true;
        port = p;
        t0 = ms();
        hwBad = false;
        if (!openEncoder()) { err = "encoder"; return false; }
        lfd = socket(AF_INET, SOCK_STREAM, 0);
        if (lfd < 0) { closeEncoder(); err = "bind"; return false; }
        int one = 1; setsockopt(lfd, SOL_SOCKET, SO_REUSEADDR, &one, sizeof one);
        sockaddr_in a{}; a.sin_family = AF_INET; a.sin_addr.s_addr = htonl(INADDR_ANY); a.sin_port = htons((uint16_t)p);
        if (bind(lfd, (sockaddr*)&a, sizeof a) != 0 || listen(lfd, 8) != 0) { close(lfd); lfd = -1; closeEncoder(); err = "bind"; return false; }
        fcntl(lfd, F_SETFL, fcntl(lfd, F_GETFL) | O_NONBLOCK);
        playing = 0; hasSlot = false; nextSlot = 0;
        { std::lock_guard<std::mutex> q(qm); aus.clear(); }
        on = true;
        acceptTh = std::thread([this] { acceptLoop(); });
        encTh = std::thread([this] { encodeLoop(); });
        sendTh = std::thread([this] { sendLoop(); });
        return true;
    }

    void stop() {
        std::lock_guard<std::mutex> g(life);
        if (!on.exchange(false)) return;
        qcv.notify_all(); fcv.notify_all();
        if (acceptTh.joinable()) acceptTh.join();
        if (lfd >= 0) { close(lfd); lfd = -1; }
        std::vector<std::shared_ptr<Client>> cs; { std::lock_guard<std::mutex> c(cm); cs = clients; }
        for (auto& c : cs) { c->dead = true; shutdown(c->fd, SHUT_RDWR); }
        { std::unique_lock<std::mutex> c(cm); aliveCv.wait_for(c, std::chrono::seconds(3), [&] { return alive == 0; }); }
        if (encTh.joinable()) encTh.join();
        if (sendTh.joinable()) sendTh.join();
        closeEncoder();
        { std::lock_guard<std::mutex> u(udpm); if (rtpFd >= 0) { close(rtpFd); rtpFd = -1; } if (rtcpFd >= 0) { close(rtcpFd); rtcpFd = -1; } }
        playing = 0;
    }

    bool running() const { return on; }
    int viewers() const { return playing; }
    int listenPort() const { return port; }
    std::string encoderName() const { const int k = encKind; return k == 2 ? "hw" : k == 1 ? "sw" : "—"; }

    /** Нужен ли кадр: сервер працює, є глядач і настав час наступного кадру. Дешево — викликають на кожному кадрі захоплення. */
    bool wantsFrame() const { return on && playing > 0 && ms() >= nextSlot; }

    /** Віддати кадр кодеру (копія в комірку; новіший кадр витісняє старий, якщо кодер ще зайнятий). */
    void feed(const uint8_t* px, int w, int h, int stride, Pix kind) {
        if (!on || !px || w <= 0 || h <= 0 || stride <= 0) return;
        const long long now = ms();
        if (now < nextSlot) return;
        nextSlot = nextSlot + (w > 2500 ? 2 * SLOT_MS : SLOT_MS);                // 4K: вдвое реже (кадр вчетверо дорожче)
        if (nextSlot < now) nextSlot = now;                    // джерело повільніше за 30 к/с — слоти не копимо
        std::lock_guard<std::mutex> g(fm);
        slot.assign(px, px + (size_t)stride * h * (kind == NV12 ? 3 : 2) / 2);
        sw = w; sh = h; ss = stride; sp = kind; hasSlot = true;
        fcv.notify_one();
    }

private:
    static long long ms() { using namespace std::chrono; return duration_cast<milliseconds>(steady_clock::now().time_since_epoch()).count(); }

    // ------------------------------------------------------------------------------------------ стан
    struct Client {
        int fd = -1; std::string ip, session;
        bool tcp = false; int chRtp = 0;                       // TCP: канал RTP у перемеженні (RTCP — наступний)
        sockaddr_in udp{};                                     // UDP: куди слати RTP
        std::atomic<bool> playing{false}, needKey{true}, dead{false};
        uint16_t seq = 0; uint32_t ssrc = 0;
        uint32_t pkts = 0, octets = 0, lastTs = 0; long long lastWall = 0, srAt = 0;   // для отчётов отправителя RTCP
        std::mutex wm;                                         // запис у TCP-сокет: відповіді RTSP і RTP-кадри з різних потоків
        long long lastMs = 0;
    };
    struct AU { std::vector<std::vector<uint8_t>> nals; bool key = false; uint32_t ts = 0; };

    std::atomic<bool> on{false};
    std::mutex life;
    int lfd = -1, port = 0;
    std::thread acceptTh, encTh, sendTh;
    std::mutex cm; std::condition_variable aliveCv; std::vector<std::shared_ptr<Client>> clients; int alive = 0;
    std::atomic<int> playing{0};
    std::mutex udpm; int rtpFd = -1, rtcpFd = -1, rtpPort = 0;
    std::mutex fm; std::condition_variable fcv; std::vector<uint8_t> slot; int sw = 0, sh = 0, ss = 0; Pix sp = UYVY; bool hasSlot = false;
    std::atomic<long long> nextSlot{0}, t0{0};
    // Кодеру — свій час без пауз (лише потік кодування). Кадри кодуються тільки коли є глядач; побачивши паузу, апаратний
    // кодер вважає кадри дуже рідкими і віддає кожен «на весь невитрачений бітрейт»: після хвилини простою — 50 Мбіт/с, після 40 — 78.
    long long encT = 0, encPrev = 0;
    VTCompressionSessionRef enc = nullptr; VTPixelTransferSessionRef xfer = nullptr; CVPixelBufferPoolRef pool = nullptr;
    CFDictionaryRef forceKey = nullptr;
    std::atomic<bool> wantKey{false}, quiet{false};
    std::mutex pm; std::condition_variable pcv; std::vector<uint8_t> sps, pps;
    std::mutex qm; std::condition_variable qcv; std::deque<AU> aus;
    std::atomic<int> encKind{0};                                           // 0 — кодера нема, 1 — програмний, 2 — апаратний
    std::atomic<bool> hwBad{false};                                        // апаратний не вийшов чи зламався — до наступного запуску сервера програмний
    std::atomic<long long> lastOut{0}; std::atomic<int> inflight{0};       // для сторожа: скільки кадрів у кодері й коли він востаннє щось віддав
    vImage_ARGBToYpCbCr conv{}; bool convOk = false;                     // BGRA → NV12 (Rec.709, видео-диапазон) в один поток
    std::vector<uint8_t> tmpY, tmpC;                                      // NV12 в полном разрешении кадра: потом масштабируем плоскости
    const bool debug = getenv("BMPCC_RTSP_DEBUG") != nullptr; double dbgXfer = 0, dbgEnc = 0; int dbgN = 0;

    void notify(const std::string& error = "") { if (onState) onState(playing, error); }

    // ------------------------------------------------------------------------------------------ кодер
    static void setProp(VTSessionRef s, CFStringRef key, CFTypeRef v) { VTSessionSetProperty(s, key, v); }
    static void setInt(VTSessionRef s, CFStringRef key, int v) { CFNumberRef n = CFNumberCreate(nullptr, kCFNumberIntType, &v); setProp(s, key, n); CFRelease(n); }

    bool openEncoder() {
        if (VTPixelTransferSessionCreate(kCFAllocatorDefault, &xfer) != noErr) { xfer = nullptr; return false; }
        setProp(xfer, kVTPixelTransferPropertyKey_ScalingMode, kVTScalingMode_Letterbox);
        setProp(xfer, kVTPixelTransferPropertyKey_RealTime, kCFBooleanTrue);
        {   // буфери NV12 1280×720, куди переносимо кадр
            CFMutableDictionaryRef at = CFDictionaryCreateMutable(kCFAllocatorDefault, 0, &kCFTypeDictionaryKeyCallBacks, &kCFTypeDictionaryValueCallBacks);
            auto put = [&](CFStringRef k, int v) { CFNumberRef n = CFNumberCreate(nullptr, kCFNumberIntType, &v); CFDictionarySetValue(at, k, n); CFRelease(n); };
            put(kCVPixelBufferWidthKey, W); put(kCVPixelBufferHeightKey, H); put(kCVPixelBufferPixelFormatTypeKey, (int)kCVPixelFormatType_420YpCbCr8BiPlanarVideoRange);
            CFDictionaryRef io = CFDictionaryCreate(nullptr, nullptr, nullptr, 0, &kCFTypeDictionaryKeyCallBacks, &kCFTypeDictionaryValueCallBacks);
            CFDictionarySetValue(at, kCVPixelBufferIOSurfacePropertiesKey, io); CFRelease(io);
            CVReturn r = CVPixelBufferPoolCreate(kCFAllocatorDefault, nullptr, at, &pool);
            CFRelease(at);
            if (r != kCVReturnSuccess) { pool = nullptr; closeEncoder(); return false; }
        }
        {   vImage_YpCbCrPixelRange range = {16, 128, 235, 240, 255, 0, 255, 1};
            convOk = vImageConvert_ARGBToYpCbCr_GenerateConversion(kvImage_ARGBToYpCbCrMatrix_ITU_R_709_2, &range, &conv, kvImageARGB8888, kvImage420Yp8_CbCr8, kvImageNoFlags) == kvImageNoError; }
        const char* force = getenv("BMPCC_RTSP_ENC");                                  // «sw» чи «hw» — лише для перевірок
        const bool onlySw = force && !strcmp(force, "sw"), onlyHw = force && !strcmp(force, "hw");
        if (!onlySw && (onlyHw || !hwBad) && openSession(HARD)) return true;
        if (!onlyHw) {
            if (!onlySw) hwBad = true;                                                  // апаратний не вийшов — далі лише програмний
            if (openSession(SOFT) || openSession(ANY)) return true;
        }
        closeEncoder();
        return false;
    }

    // Одна спроба відкрити сесію кодера. HARD — лише апаратний (без тихої підміни програмним: підміну робимо самі), SOFT — лише
    // програмний Apple, ANY — як вирішить система.
    enum Mode { SOFT = 0, HARD = 1, ANY = 2 };
    bool openSession(int mode) {
        dropSession(true);
        CFMutableDictionaryRef spec = CFDictionaryCreateMutable(kCFAllocatorDefault, 0, &kCFTypeDictionaryKeyCallBacks, &kCFTypeDictionaryValueCallBacks);
        if (mode == HARD) {
            CFDictionarySetValue(spec, kVTVideoEncoderSpecification_EnableHardwareAcceleratedVideoEncoder, kCFBooleanTrue);
            CFDictionarySetValue(spec, kVTVideoEncoderSpecification_RequireHardwareAcceleratedVideoEncoder, kCFBooleanTrue);
        } else if (mode == SOFT) CFDictionarySetValue(spec, kVTVideoEncoderSpecification_EnableHardwareAcceleratedVideoEncoder, kCFBooleanFalse);
        VTCompressionSessionRef sess = nullptr;
        const OSStatus e = VTCompressionSessionCreate(kCFAllocatorDefault, W, H, kCMVideoCodecType_H264, spec, nullptr, nullptr, &RtspServer::outCb, this, &sess);
        CFRelease(spec);
        if (e != noErr || !sess) { if (debug) fprintf(stderr, "[rtsp] кодер (%s) не відкрився: %d\n", mode == HARD ? "апаратний" : mode == SOFT ? "програмний" : "системний", (int)e); return false; }
        enc = sess;
        setProp(enc, kVTCompressionPropertyKey_RealTime, kCFBooleanTrue);
        setProp(enc, kVTCompressionPropertyKey_ProfileLevel, kVTProfileLevel_H264_Main_AutoLevel);
        setProp(enc, kVTCompressionPropertyKey_AllowFrameReordering, kCFBooleanFalse);
        setInt(enc, kVTCompressionPropertyKey_AverageBitRate, 3000000);
        {   // не більше ≈4,5 Мбіт/с на будь-якій секунді (байтів, секунд)
            int bytes = 4500000 / 8; double sec = 1.0;
            CFNumberRef a = CFNumberCreate(nullptr, kCFNumberIntType, &bytes), b = CFNumberCreate(nullptr, kCFNumberDoubleType, &sec);
            const void* v[2] = {a, b}; CFArrayRef arr = CFArrayCreate(nullptr, v, 2, &kCFTypeArrayCallBacks);
            setProp(enc, kVTCompressionPropertyKey_DataRateLimits, arr); CFRelease(arr); CFRelease(a); CFRelease(b);
        }
        setInt(enc, kVTCompressionPropertyKey_MaxKeyFrameInterval, 60);
        { double d = 2.0; CFNumberRef n = CFNumberCreate(nullptr, kCFNumberDoubleType, &d); setProp(enc, kVTCompressionPropertyKey_MaxKeyFrameIntervalDuration, n); CFRelease(n); }
        setInt(enc, kVTCompressionPropertyKey_ExpectedFrameRate, 30);
        setProp(enc, kVTCompressionPropertyKey_H264EntropyMode, kVTH264EntropyMode_CABAC);
        setProp(enc, kVTCompressionPropertyKey_ColorPrimaries, kCVImageBufferColorPrimaries_ITU_R_709_2);
        setProp(enc, kVTCompressionPropertyKey_TransferFunction, kCVImageBufferTransferFunction_ITU_R_709_2);
        setProp(enc, kVTCompressionPropertyKey_YCbCrMatrix, kCVImageBufferYCbCrMatrix_ITU_R_709_2);
        VTCompressionSessionPrepareToEncodeFrames(enc);
        const void* k[1] = {kVTEncodeFrameOptionKey_ForceKeyFrame}; const void* vv[1] = {kCFBooleanTrue};
        forceKey = CFDictionaryCreate(nullptr, k, vv, 1, &kCFTypeDictionaryKeyCallBacks, &kCFTypeDictionaryValueCallBacks);
        // прогрів: два чорних кадри; з першого ключового беремо SPS/PPS (для SDP), у чергу відправки вони не йдуть
        { std::lock_guard<std::mutex> g(pm); sps.clear(); pps.clear(); }
        quiet = true;
        for (int i = 0; i < 2; i++) {
            CVPixelBufferRef b = nullptr;
            if (CVPixelBufferPoolCreatePixelBuffer(nullptr, pool, &b) != kCVReturnSuccess || !b) break;
            CVPixelBufferLockBaseAddress(b, 0);
            for (size_t pl = 0; pl < CVPixelBufferGetPlaneCount(b); pl++)
                memset(CVPixelBufferGetBaseAddressOfPlane(b, pl), pl == 0 ? 16 : 128, CVPixelBufferGetBytesPerRowOfPlane(b, pl) * CVPixelBufferGetHeightOfPlane(b, pl));
            CVPixelBufferUnlockBaseAddress(b, 0);
            tagColor(b);
            VTCompressionSessionEncodeFrame(enc, b, CMTimeMake(i * 33, 1000), kCMTimeInvalid, i == 0 ? forceKey : nullptr, nullptr, nullptr);
            CFRelease(b);
        }
        VTCompressionSessionCompleteFrames(enc, kCMTimeInvalid);
        bool got;
        { std::unique_lock<std::mutex> g(pm); got = pcv.wait_for(g, std::chrono::seconds(3), [&] { return !sps.empty() && !pps.empty(); }); }
        quiet = false;
        if (!got) { if (debug) fprintf(stderr, "[rtsp] кодер (режим %d) не віддав SPS/PPS за 3 с\n", mode); dropSession(false); return false; }
        int kind = mode == HARD ? 2 : 1;
        if (mode == ANY) {                                                              // система вибрала сама — спитаємо, який
            CFTypeRef u = nullptr;
            if (VTSessionCopyProperty(enc, kVTCompressionPropertyKey_UsingHardwareAcceleratedVideoEncoder, kCFAllocatorDefault, &u) == noErr && u == kCFBooleanTrue) kind = 2;
            if (u) CFRelease(u);
        }
        if (debug) {
            CFTypeRef id = nullptr; char nm[160] = "?";
            if (VTSessionCopyProperty(enc, CFSTR("EncoderID"), kCFAllocatorDefault, &id) == noErr && id && CFGetTypeID(id) == CFStringGetTypeID()) CFStringGetCString((CFStringRef)id, nm, sizeof nm, kCFStringEncodingUTF8);
            if (id) CFRelease(id);
            fprintf(stderr, "[rtsp] кодер: %s (%s)\n", kind == 2 ? "апаратний" : "програмний", nm);
        }
        encKind = kind; inflight = 0; lastOut = ms(); encT = 1000; encPrev = 0;
        return true;
    }

    // Сесія кодера. flush = true: дочекатись кадрів, що вже в роботі; завислий кодер чекати не можна — тоді false.
    void dropSession(bool flush) {
        if (enc) { if (flush) VTCompressionSessionCompleteFrames(enc, kCMTimeInvalid); VTCompressionSessionInvalidate(enc); CFRelease(enc); enc = nullptr; }
        if (forceKey) { CFRelease(forceKey); forceKey = nullptr; }
        encKind = 0;
    }
    void closeEncoder(bool flush = true) {
        dropSession(flush);
        if (xfer) { VTPixelTransferSessionInvalidate(xfer); CFRelease(xfer); xfer = nullptr; }
        if (pool) { CVPixelBufferPoolRelease(pool); pool = nullptr; }
    }

    static void tagColor(CVPixelBufferRef b) {                 // HD: матриця, основні кольори й передавальна функція Rec.709
        CVBufferSetAttachment(b, kCVImageBufferYCbCrMatrixKey, kCVImageBufferYCbCrMatrix_ITU_R_709_2, kCVAttachmentMode_ShouldPropagate);
        CVBufferSetAttachment(b, kCVImageBufferColorPrimariesKey, kCVImageBufferColorPrimaries_ITU_R_709_2, kCVAttachmentMode_ShouldPropagate);
        CVBufferSetAttachment(b, kCVImageBufferTransferFunctionKey, kCVImageBufferTransferFunction_ITU_R_709_2, kCVAttachmentMode_ShouldPropagate);
    }

    // BGRA → NV12 1280×720 (пропорції зберігаємо, поля чорні). Усе в один потік vImage: VideoToolbox на BGRA ділить кадр на всі
    // потоки процесора, і на 36-потоковому Mac це 34 мс процесорного часу на кадр проти 9 мс тут (стенд 08.12.2026, 1080p).
    // Спершу переводимо в NV12 у повному розмірі (дешево), потім зменшуємо плоскості (масштаб BGRA вчетверо дорожчий).
    bool bgraToNV12(const uint8_t* px, int w, int h, int stride, CVPixelBufferRef dst) {
        if (!convOk || w < 2 || h < 2) return false;
        int fw = W, fh = H;
        if ((long long)w * H > (long long)h * W) fh = (int)((long long)W * h / w) & ~1;      // ширше 16:9 — поля зверху й знизу
        else fw = (int)((long long)H * w / h) & ~1;                                          // вужче — з боків
        if (fw < 2) fw = 2;
        if (fh < 2) fh = 2;
        const int ox = ((W - fw) / 2) & ~1, oy = ((H - fh) / 2) & ~1;
        uint8_t* dy = (uint8_t*)CVPixelBufferGetBaseAddressOfPlane(dst, 0); const size_t ry = CVPixelBufferGetBytesPerRowOfPlane(dst, 0);
        uint8_t* dc = (uint8_t*)CVPixelBufferGetBaseAddressOfPlane(dst, 1); const size_t rc = CVPixelBufferGetBytesPerRowOfPlane(dst, 1);
        if (fw != W || fh != H) { memset(dy, 16, ry * H); memset(dc, 128, rc * (H / 2)); }
        tmpY.resize((size_t)w * h); tmpC.resize((size_t)w * (h / 2));
        vImage_Buffer s = {(void*)px, (vImagePixelCount)h, (vImagePixelCount)w, (size_t)stride};
        vImage_Buffer y = {tmpY.data(), (vImagePixelCount)h, (vImagePixelCount)w, (size_t)w}, c = {tmpC.data(), (vImagePixelCount)(h / 2), (vImagePixelCount)(w / 2), (size_t)w};
        const uint8_t perm[4] = {3, 2, 1, 0};                                                // у пам'яті B,G,R,A → A,R,G,B
        if (vImageConvert_ARGB8888To420Yp8_CbCr8(&s, &y, &c, &conv, perm, kvImageDoNotTile) != kvImageNoError) return false;
        vImage_Buffer oy_ = {dy + (size_t)oy * ry + ox, (vImagePixelCount)fh, (vImagePixelCount)fw, ry};
        vImage_Buffer oc_ = {dc + (size_t)(oy / 2) * rc + ox, (vImagePixelCount)(fh / 2), (vImagePixelCount)(fw / 2), rc};
        return vImageScale_Planar8(&y, &oy_, nullptr, kvImageDoNotTile) == kvImageNoError && vImageScale_CbCr8(&c, &oc_, nullptr, kvImageDoNotTile) == kvImageNoError;
    }

    // Кадр з комірки → NV12 1280×720 → кодер. Лише потік кодування.
    void encodeOne(const std::vector<uint8_t>& px, int w, int h, int stride, Pix kind) {
        if (!enc) return;
        if (inflight > 8 && ms() - lastOut > 2000) {                    // кодер прийняв кадри, а віддати нічого не може — завис
            fprintf(stderr, "[rtsp] кодер (%s) 2 с не віддає кадрів — відкриваємо знову%s\n", encoderName().c_str(), encKind == 2 ? ", далі програмний" : "");
            if (encKind == 2) hwBad = true;
            closeEncoder(false); openEncoder(); wantKey = true;
            return;
        }
        CVPixelBufferRef dst = nullptr;
        if (CVPixelBufferPoolCreatePixelBuffer(nullptr, pool, &dst) != kCVReturnSuccess || !dst) return;
        tagColor(dst);
        const auto a0 = std::chrono::steady_clock::now();
        bool ok = false;
        if (kind == NV12) {                                                                   // уже потрібний розмір: лише переписати рядки
            CVPixelBufferLockBaseAddress(dst, 0);
            for (int pl = 0; pl < 2; pl++) {
                uint8_t* d = (uint8_t*)CVPixelBufferGetBaseAddressOfPlane(dst, pl); const size_t rb = CVPixelBufferGetBytesPerRowOfPlane(dst, pl);
                const uint8_t* s0 = px.data() + (pl ? (size_t)W * H : 0);
                for (int y = 0; y < (pl ? H / 2 : H); y++) memcpy(d + (size_t)y * rb, s0 + (size_t)y * W, W);
            }
            CVPixelBufferUnlockBaseAddress(dst, 0); ok = true;
        } else if (kind == BGRA) {
            CVPixelBufferLockBaseAddress(dst, 0);
            ok = bgraToNV12(px.data(), w & ~1, h & ~1, stride, dst);
            CVPixelBufferUnlockBaseAddress(dst, 0);
        } else {                                                                              // UYVY: VideoToolbox, на ньому це дешево (3 мс на кадр)
            CVPixelBufferRef src = nullptr;
            if (CVPixelBufferCreateWithBytes(nullptr, w, h, kCVPixelFormatType_422YpCbCr8, (void*)px.data(), stride, nullptr, nullptr, nullptr, &src) == kCVReturnSuccess && src) {
                tagColor(src);
                ok = VTPixelTransferSessionTransferImage(xfer, src, dst) == noErr;
                CFRelease(src);
            }
        }
        if (ok) {
            const auto a1 = std::chrono::steady_clock::now();
            const long long t = 1000 + (ms() - t0);                  // справжній час кадру — для міток RTP
            long long step = encPrev ? t - encPrev : 33;
            if (step > 500) step = 33;                               // пауза (не було глядачів чи сигналу) — кодер її не бачить
            encT += step < 1 ? 1 : step; encPrev = t;
            OSStatus e = VTCompressionSessionEncodeFrame(enc, dst, CMTimeMake(encT, 1000), kCMTimeInvalid, wantKey.exchange(false) ? forceKey : nullptr, (void*)(intptr_t)t, nullptr);
            if (e != noErr) { if (encKind == 2) hwBad = true; closeEncoder(); openEncoder(); wantKey = true; }   // сесія зламалась (після сну системи, збою відеокарти) — відкриваємо знову
            else inflight++;
            if (debug) {
                const auto a2 = std::chrono::steady_clock::now();
                dbgXfer += std::chrono::duration<double, std::milli>(a1 - a0).count(); dbgEnc += std::chrono::duration<double, std::milli>(a2 - a1).count();
                if (++dbgN % 100 == 0) { fprintf(stderr, "[rtsp] за кадр: перетворення %.1f мс, кодер %.1f мс (%d кадрів, кодер %s)\n", dbgXfer / 100, dbgEnc / 100, dbgN, encoderName().c_str()); dbgXfer = dbgEnc = 0; }
            }
        }
        CFRelease(dst);
    }

    void encodeLoop() {
        pthread_set_qos_class_self_np(QOS_CLASS_UTILITY, 0);            // эфир важнее предпросмотра пульта
        std::vector<uint8_t> px;
        while (on) {
            int w, h, st; Pix kind;
            {
                std::unique_lock<std::mutex> g(fm);
                fcv.wait_for(g, std::chrono::milliseconds(200), [&] { return hasSlot || !on; });
                if (!on) break;
                if (!hasSlot) continue;
                px.swap(slot); w = sw; h = sh; st = ss; kind = sp; hasSlot = false;
            }
            if (playing > 0) encodeOne(px, w, h, st, kind);
        }
    }

    static void outCb(void* ref, void* frameMs, OSStatus st, VTEncodeInfoFlags, CMSampleBufferRef sb) {
        RtspServer* self = static_cast<RtspServer*>(ref);
        self->inflight--; self->lastOut = ms();                          // колбек приходить і для відкинутих кадрів (sb порожній)
        if (st != noErr || !sb || !CMSampleBufferDataIsReady(sb)) return;
        self->encoded(sb, (long long)(intptr_t)frameMs);
    }

    // Готовий кадр H.264 (формат AVCC: довжина + NAL) → список NAL у «access unit» для відправки.
    void encoded(CMSampleBufferRef sb, long long frameMs) {
        bool key = true;
        if (CFArrayRef a = CMSampleBufferGetSampleAttachmentsArray(sb, false)) if (CFArrayGetCount(a) > 0) {
            CFDictionaryRef d = (CFDictionaryRef)CFArrayGetValueAtIndex(a, 0);
            CFBooleanRef ns = (CFBooleanRef)CFDictionaryGetValue(d, kCMSampleAttachmentKey_NotSync);
            if (ns && CFBooleanGetValue(ns)) key = false;
        }
        CMFormatDescriptionRef fd = CMSampleBufferGetFormatDescription(sb);
        AU au; au.key = key;
        int nlen = 4;
        if (fd) {
            const uint8_t *s = nullptr, *p = nullptr; size_t sl = 0, pl = 0, cnt = 0; int n1 = 4, n2 = 4;
            if (CMVideoFormatDescriptionGetH264ParameterSetAtIndex(fd, 0, &s, &sl, &cnt, &n1) == noErr &&
                CMVideoFormatDescriptionGetH264ParameterSetAtIndex(fd, 1, &p, &pl, &cnt, &n2) == noErr && sl > 3 && pl > 0) {
                nlen = n1;
                if (key) {
                    { std::lock_guard<std::mutex> g(pm); sps.assign(s, s + sl); pps.assign(p, p + pl); }
                    pcv.notify_all();
                    au.nals.emplace_back(s, s + sl); au.nals.emplace_back(p, p + pl);
                }
            }
        }
        if (quiet) return;
        CMBlockBufferRef bb = CMSampleBufferGetDataBuffer(sb); if (!bb) return;
        size_t total = 0; char* data = nullptr;
        if (CMBlockBufferGetDataPointer(bb, 0, nullptr, &total, &data) != kCMBlockBufferNoErr || !data) return;
        size_t off = 0;
        while (off + nlen <= total) {
            uint32_t len = 0; for (int i = 0; i < nlen; i++) len = (len << 8) | (uint8_t)data[off + i];
            off += nlen; if (len == 0 || off + len > total) break;
            const uint8_t* n = (const uint8_t*)data + off;
            const int type = n[0] & 0x1F;
            if (type != 9 && type != 12) au.nals.emplace_back(n, n + len);               // без «роздільників» AU і заповнювачів
            off += len;
        }
        if (au.nals.empty()) return;
        au.ts = (uint32_t)(frameMs * 90);                                              // 90 кГц, за справжнім часом кадру
        { std::lock_guard<std::mutex> g(qm); aus.push_back(std::move(au)); while (aus.size() > 30) aus.pop_front(); }
        qcv.notify_one();
    }

    // ------------------------------------------------------------------------------------------ відправка RTP
    static bool sendAll(int fd, const uint8_t* p, size_t n) {
        while (n) { ssize_t w = send(fd, p, n, 0); if (w <= 0) { if (w < 0 && errno == EINTR) continue; return false; } p += w; n -= (size_t)w; }
        return true;
    }
    void rtp(const std::shared_ptr<Client>& c, const uint8_t* pkt, size_t n) {
        if (c->dead) return;
        if (c->tcp) {
            std::vector<uint8_t> b(4 + n); b[0] = '$'; b[1] = (uint8_t)c->chRtp; b[2] = (uint8_t)(n >> 8); b[3] = (uint8_t)n; memcpy(b.data() + 4, pkt, n);
            std::lock_guard<std::mutex> g(c->wm);
            if (!sendAll(c->fd, b.data(), b.size())) { c->dead = true; shutdown(c->fd, SHUT_RDWR); }   // клієнт не встигає — відключаємо
        } else if (rtpFd >= 0) sendto(rtpFd, pkt, n, 0, (const sockaddr*)&c->udp, sizeof c->udp);
    }
    void sendAU(const std::shared_ptr<Client>& c, const AU& au) {
        if (c->needKey) { if (!au.key) return; c->needKey = false; }                   // глядач починає з ключового кадру
        const size_t MTU = 1400;                                                      // RTP-пакет ≤ 1400 байтів
        std::vector<uint8_t> pk; pk.reserve(MTU + 16);
        int burst = 0;
        auto head = [&](bool marker) {
            pk.clear(); pk.push_back(0x80); pk.push_back((uint8_t)((marker ? 0x80 : 0) | 96));
            pk.push_back((uint8_t)(c->seq >> 8)); pk.push_back((uint8_t)c->seq); c->seq++;
            for (int i = 3; i >= 0; i--) pk.push_back((uint8_t)(au.ts >> (8 * i)));
            for (int i = 3; i >= 0; i--) pk.push_back((uint8_t)(c->ssrc >> (8 * i)));
        };
        auto out = [&] { rtp(c, pk.data(), pk.size()); c->pkts++; c->octets += (uint32_t)(pk.size() - 12); if (!c->tcp && ++burst % 8 == 0) usleep(400); };   // UDP: ключовий кадр — десятки пакетів, не вмикаємо їх «пачкою»
        c->lastTs = au.ts; c->lastWall = ms();
        for (size_t i = 0; i < au.nals.size(); i++) {
            const auto& nal = au.nals[i]; const bool lastNal = i + 1 == au.nals.size();
            if (nal.size() <= MTU - 12) { head(lastNal); pk.insert(pk.end(), nal.begin(), nal.end()); out(); continue; }
            const uint8_t ind = (nal[0] & 0xE0) | 28, type = nal[0] & 0x1F;           // FU-A
            size_t off = 1; bool first = true;
            while (off < nal.size()) {
                const size_t n = std::min(nal.size() - off, MTU - 12 - 2); const bool last = off + n == nal.size();
                head(lastNal && last); pk.push_back(ind); pk.push_back((uint8_t)((first ? 0x80 : 0) | (last ? 0x40 : 0) | type));
                pk.insert(pk.end(), nal.begin() + off, nal.begin() + off + n); out();
                off += n; first = false;
            }
        }
    }
    // Отчёт отправителя RTCP (RFC 3550): связывает время RTP с часами — часть клиентов (live555 и др.) без него не синхронизируется.
    void sendSR(const std::shared_ptr<Client>& c, long long now) {
        timeval tv; gettimeofday(&tv, nullptr);
        const uint32_t sec = (uint32_t)(tv.tv_sec + 2208988800ULL), frac = (uint32_t)(((uint64_t)tv.tv_usec << 32) / 1000000ULL);
        const uint32_t rtpNow = c->lastTs + (uint32_t)((now - c->lastWall) * 90);
        uint8_t b[28 + 16]; size_t n = 0;
        auto u32 = [&](uint32_t v) { for (int i = 3; i >= 0; i--) b[n++] = (uint8_t)(v >> (8 * i)); };
        b[n++] = 0x80; b[n++] = 200; b[n++] = 0; b[n++] = 6;                 // SR, длина 6 слов после заголовка
        u32(c->ssrc); u32(sec); u32(frac); u32(rtpNow); u32(c->pkts); u32(c->octets);
        if (c->tcp) {
            std::vector<uint8_t> f(4 + n); f[0] = '$'; f[1] = (uint8_t)(c->chRtp + 1); f[2] = (uint8_t)(n >> 8); f[3] = (uint8_t)n; memcpy(f.data() + 4, b, n);
            std::lock_guard<std::mutex> g(c->wm);
            if (!sendAll(c->fd, f.data(), f.size())) { c->dead = true; shutdown(c->fd, SHUT_RDWR); }
        } else if (rtcpFd >= 0) {
            sockaddr_in a = c->udp; a.sin_port = htons((uint16_t)(ntohs(a.sin_port) + 1));
            sendto(rtcpFd, b, n, 0, (const sockaddr*)&a, sizeof a);
        }
    }
    void sendLoop() {
        pthread_set_qos_class_self_np(QOS_CLASS_UTILITY, 0);
        while (on) {
            AU au;
            {
                std::unique_lock<std::mutex> g(qm);
                qcv.wait_for(g, std::chrono::milliseconds(200), [&] { return !aus.empty() || !on; });
                if (!on) break;
                if (aus.empty()) { g.unlock(); srPass(); continue; }
                au = std::move(aus.front()); aus.pop_front();
            }
            std::vector<std::shared_ptr<Client>> cs; { std::lock_guard<std::mutex> g(cm); cs = clients; }
            for (auto& c : cs) if (c->playing && !c->dead) sendAU(c, au);
        }
    }
    void srPass() {                                                           // раз в ~2 с каждому, кому уже слали кадры
        const long long now = ms();
        std::vector<std::shared_ptr<Client>> cs; { std::lock_guard<std::mutex> g(cm); cs = clients; }
        for (auto& c : cs) if (c->playing && !c->dead && c->pkts > 0 && now - c->srAt >= 2000) { c->srAt = now; sendSR(c, now); }
    }

    // ------------------------------------------------------------------------------------------ RTSP
    bool ensureUdp() {
        std::lock_guard<std::mutex> g(udpm);
        if (rtpFd >= 0) return true;
        for (int p = 6970; p < 7100; p += 2) {
            int a = socket(AF_INET, SOCK_DGRAM, 0), b = socket(AF_INET, SOCK_DGRAM, 0);
            if (a < 0 || b < 0) { if (a >= 0) close(a); if (b >= 0) close(b); return false; }
            sockaddr_in sa{}; sa.sin_family = AF_INET; sa.sin_addr.s_addr = htonl(INADDR_ANY);
            sa.sin_port = htons((uint16_t)p); const bool o1 = bind(a, (sockaddr*)&sa, sizeof sa) == 0;
            sa.sin_port = htons((uint16_t)(p + 1)); const bool o2 = bind(b, (sockaddr*)&sa, sizeof sa) == 0;
            if (o1 && o2) { int sb = 1 << 20; setsockopt(a, SOL_SOCKET, SO_SNDBUF, &sb, sizeof sb); rtpFd = a; rtcpFd = b; rtpPort = p; return true; }
            close(a); close(b);
        }
        return false;
    }

    static std::string b64(const std::vector<uint8_t>& d) {
        static const char* T = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/";
        std::string o; size_t i = 0;
        for (; i + 2 < d.size(); i += 3) { uint32_t v = d[i] << 16 | d[i + 1] << 8 | d[i + 2]; o += T[v >> 18]; o += T[(v >> 12) & 63]; o += T[(v >> 6) & 63]; o += T[v & 63]; }
        if (i + 1 == d.size()) { uint32_t v = d[i] << 16; o += T[v >> 18]; o += T[(v >> 12) & 63]; o += "=="; }
        else if (i + 2 == d.size()) { uint32_t v = d[i] << 16 | d[i + 1] << 8; o += T[v >> 18]; o += T[(v >> 12) & 63]; o += T[(v >> 6) & 63]; o += '='; }
        return o;
    }

    static std::string lower(std::string s) { for (auto& ch : s) ch = (char)tolower((unsigned char)ch); return s; }
    // Значення заголовка запиту (без урахування регістру), порожньо — якщо нема.
    static std::string header(const std::string& req, const char* name) {
        const std::string key = lower(std::string(name) + ":");
        size_t pos = req.find("\r\n");
        while (pos != std::string::npos && pos + 2 < req.size()) {
            const size_t b = pos + 2, e = req.find("\r\n", b);
            const std::string line = req.substr(b, e == std::string::npos ? std::string::npos : e - b);
            if (lower(line).compare(0, key.size(), key) == 0) {
                size_t v = key.size(); while (v < line.size() && (line[v] == ' ' || line[v] == '\t')) v++;
                return line.substr(v);
            }
            pos = e;
        }
        return "";
    }
    static std::string hostOf(const std::string& url) {          // rtsp://хост[:порт]/шлях → хост
        size_t s = url.find("://"); s = s == std::string::npos ? 0 : s + 3;
        size_t e = url.find_first_of(":/", s);
        return url.substr(s, e == std::string::npos ? std::string::npos : e - s);
    }

    std::string sdp(const std::string& host) {
        std::string s, p, prof = "4D001F";
        { std::lock_guard<std::mutex> g(pm); s = b64(sps); p = b64(pps); if (sps.size() > 3) { char b[8]; snprintf(b, sizeof b, "%02X%02X%02X", sps[1], sps[2], sps[3]); prof = b; } }
        return "v=0\r\no=- 0 0 IN IP4 " + host + "\r\ns=BMPCC Control\r\nc=IN IP4 0.0.0.0\r\nt=0 0\r\na=control:*\r\na=range:npt=now-\r\n"
               "m=video 0 RTP/AVP 96\r\na=rtpmap:96 H264/90000\r\na=fmtp:96 packetization-mode=1;profile-level-id=" + prof +
               ";sprop-parameter-sets=" + s + "," + p + "\r\na=control:trackID=0\r\n";
    }

    void acceptLoop() {
        while (on) {
            pollfd pf{lfd, POLLIN, 0};
            if (poll(&pf, 1, 200) <= 0) continue;
            sockaddr_in a{}; socklen_t al = sizeof a;
            const int fd = accept(lfd, (sockaddr*)&a, &al);
            if (fd < 0) continue;
            int one = 1; setsockopt(fd, SOL_SOCKET, SO_NOSIGPIPE, &one, sizeof one); setsockopt(fd, IPPROTO_TCP, TCP_NODELAY, &one, sizeof one);
            timeval rv{1, 0}, sv{0, 400000}; setsockopt(fd, SOL_SOCKET, SO_RCVTIMEO, &rv, sizeof rv); setsockopt(fd, SOL_SOCKET, SO_SNDTIMEO, &sv, sizeof sv);
            fcntl(fd, F_SETFL, fcntl(fd, F_GETFL) & ~O_NONBLOCK);
            auto c = std::make_shared<Client>();
            c->fd = fd; { char ip[32] = {0}; inet_ntop(AF_INET, &a.sin_addr, ip, sizeof ip); c->ip = ip; }
            c->ssrc = (uint32_t)arc4random(); c->seq = (uint16_t)arc4random(); c->lastMs = ms();
            { std::lock_guard<std::mutex> g(cm); clients.push_back(c); alive++; }
            std::thread([this, c] { serve(c); }).detach();
        }
    }

    void serve(std::shared_ptr<Client> c) {
        std::string buf; char tmp[4096];
        bool wasPlaying = false;
        while (on && !c->dead) {
            const ssize_t n = recv(c->fd, tmp, sizeof tmp, 0);
            if (n == 0) break;
            if (n < 0) {
                if (errno == EAGAIN || errno == EWOULDBLOCK || errno == EINTR) {
                    if (!c->tcp && c->playing && ms() - c->lastMs > 75000) break;   // UDP-глядач мовчить понад 75 с — пішов без TEARDOWN
                    continue;
                }
                break;
            }
            buf.append(tmp, (size_t)n); c->lastMs = ms();
            bool done = false;
            while (!buf.empty() && !done) {
                if (buf[0] == '$') {                                                // перемежений RTCP від клієнта — не потрібен
                    if (buf.size() < 4) break;
                    const size_t len = ((uint8_t)buf[2] << 8) | (uint8_t)buf[3];
                    if (buf.size() < 4 + len) break;
                    buf.erase(0, 4 + len); continue;
                }
                const size_t e = buf.find("\r\n\r\n");
                if (e == std::string::npos) { if (buf.size() > 16384) done = true; break; }
                const std::string req = buf.substr(0, e + 4);
                const std::string cl = header(req, "Content-Length"); const size_t body = cl.empty() ? 0 : (size_t)std::max(0, atoi(cl.c_str()));
                if (buf.size() < e + 4 + body) break;
                buf.erase(0, e + 4 + body);
                if (!handle(c, req)) done = true;
                if (c->playing != wasPlaying) { wasPlaying = c->playing; playing += wasPlaying ? 1 : -1; notify(); }
            }
            if (done) break;
        }
        c->dead = true;
        if (wasPlaying) { playing--; }
        ::close(c->fd);
        { std::lock_guard<std::mutex> g(cm); clients.erase(std::remove(clients.begin(), clients.end(), c), clients.end()); alive--; }
        aliveCv.notify_all();
        notify();
    }

    // Один запит RTSP. false — закрити з'єднання.
    bool handle(const std::shared_ptr<Client>& c, const std::string& req) {
        const size_t le = req.find("\r\n");
        const std::string line = req.substr(0, le);
        const size_t s1 = line.find(' '), s2 = line.find(' ', s1 + 1);
        if (s1 == std::string::npos || s2 == std::string::npos) return false;
        const std::string method = line.substr(0, s1), url = line.substr(s1 + 1, s2 - s1 - 1);
        const std::string cseq = header(req, "CSeq");
        auto reply = [&](int code, const char* text, const std::string& extra = "", const std::string& bodyType = "", const std::string& body = "") {
            std::string r = "RTSP/1.0 " + std::to_string(code) + " " + text + "\r\nCSeq: " + (cseq.empty() ? "0" : cseq) + "\r\nServer: BMPCC-Control\r\n" + extra;
            if (!body.empty()) r += "Content-Type: " + bodyType + "\r\nContent-Length: " + std::to_string(body.size()) + "\r\n";
            r += "\r\n" + body;
            std::lock_guard<std::mutex> g(c->wm);
            return sendAll(c->fd, (const uint8_t*)r.data(), r.size());
        };
        std::string base = url; if (base.empty() || base.back() != '/') base += '/';
        const std::string sess = c->session.empty() ? "" : "Session: " + c->session + ";timeout=60\r\n";
        if (method == "OPTIONS") return reply(200, "OK", "Public: OPTIONS, DESCRIBE, SETUP, PLAY, PAUSE, TEARDOWN, GET_PARAMETER, SET_PARAMETER\r\n");
        if (method == "DESCRIBE") {
            { std::lock_guard<std::mutex> g(pm); if (sps.empty()) return reply(503, "Service Unavailable"); }
            std::string cb = url; const size_t t = cb.find("trackID="); if (t != std::string::npos) cb = cb.substr(0, t);
            if (cb.empty() || cb.back() != '/') cb += '/';
            return reply(200, "OK", "Content-Base: " + cb + "\r\n", "application/sdp", sdp(hostOf(url)));
        }
        if (method == "SETUP") {
            // Transport: перший прийнятний варіант (клієнт може запропонувати кілька через кому)
            const std::string tr = header(req, "Transport");
            bool tcp = false, udp = false; int ch = 0, cp = 0;
            size_t from = 0;
            while (from <= tr.size() && !tcp && !udp) {
                size_t to = tr.find(',', from); if (to == std::string::npos) to = tr.size();
                const std::string t = lower(tr.substr(from, to - from)); from = to + 1;
                if (t.find("multicast") != std::string::npos) continue;
                if (t.find("rtp/avp/tcp") != std::string::npos || t.find("interleaved=") != std::string::npos) {
                    tcp = true; const size_t p = t.find("interleaved="); if (p != std::string::npos) ch = atoi(t.c_str() + p + 12);
                } else if (t.find("rtp/avp") != std::string::npos) {
                    const size_t p = t.find("client_port="); if (p != std::string::npos) { cp = atoi(t.c_str() + p + 12); udp = cp > 0; }
                }
            }
            if (!tcp && !udp) return reply(461, "Unsupported Transport");
            if (c->session.empty()) { char b[16]; snprintf(b, sizeof b, "%08X", (unsigned)arc4random()); c->session = b; }
            std::string t;
            if (tcp) { c->tcp = true; c->chRtp = ch; t = "RTP/AVP/TCP;unicast;interleaved=" + std::to_string(ch) + "-" + std::to_string(ch + 1) + ";ssrc=" + hex8(c->ssrc); }
            else {
                if (!ensureUdp()) return reply(500, "Internal Server Error");
                c->tcp = false; c->udp = {}; c->udp.sin_family = AF_INET; c->udp.sin_port = htons((uint16_t)cp);
                inet_pton(AF_INET, c->ip.c_str(), &c->udp.sin_addr);
                t = "RTP/AVP;unicast;client_port=" + std::to_string(cp) + "-" + std::to_string(cp + 1) + ";server_port=" + std::to_string(rtpPort) + "-" + std::to_string(rtpPort + 1) + ";ssrc=" + hex8(c->ssrc);
            }
            return reply(200, "OK", "Transport: " + t + "\r\nSession: " + c->session + ";timeout=60\r\n");
        }
        if (method == "PLAY") {
            if (c->session.empty()) return reply(454, "Session Not Found");
            c->needKey = true; c->playing = true; wantKey = true;
            return reply(200, "OK", "Range: npt=0.000-\r\nRTP-Info: url=" + base + "trackID=0;seq=" + std::to_string(c->seq) + "\r\n" + sess);
        }
        if (method == "PAUSE") { c->playing = false; return reply(200, "OK", sess); }
        if (method == "GET_PARAMETER" || method == "SET_PARAMETER") return reply(200, "OK", sess);
        if (method == "TEARDOWN") { reply(200, "OK", sess); c->playing = false; return false; }
        return reply(501, "Not Implemented");
    }
    static std::string hex8(uint32_t v) { char b[16]; snprintf(b, sizeof b, "%08X", v); return b; }
};
