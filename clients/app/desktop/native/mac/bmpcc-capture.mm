// bmpcc-capture — захоплення відео для BMPCC Control на macOS: карти Blackmagic DeckLink / UltraStudio (DeckLink SDK) і
// камери AVFoundation (USB-HDMI адаптери, веб-камери, віртуальні камери OBS/NDI), джерела NDI в мережі (вихід Wirecast,
// OBS, vMix — через встановлену в системі бібліотеку NDI). Окремий процес: збій драйвера чи пристрою не зачіпає пульт
// (ним керують камерою й головою під час зйомки).
//
//   bmpcc-capture list [--test]
//   bmpcc-capture list-ndi                 — джерела NDI (пошук у мережі триває до 3 с, тому окремо)
//   bmpcc-capture faces                    — пошук облич на кадрах, які присилає програма (faces.h)
//   bmpcc-capture run --device <id> [--mode <id>|auto] [--maxw 1280] [--share <назва>] [--ptz] [--rtsp <порт>]
//                    --share — програмний сплиттер: сигнал пристрою віддається далі джерелом NDI з цією назвою
//                    --ptz   — джерело NDI оголошує себе PTZ-камерою: пульт (Fomako KC608 тощо) керує нею через NDI
//                    --device ptz:slate — лише джерело для пульта: маленька заставка замість відео (коли сплиттера нема)
//                    --rtsp  — той самий сигнал ще й як H.264 по RTSP (rtsp://адреса:порт/live): картинка на моніторі PTZ-пульта
//                              чи в будь-якій програмі (rtsp.h)
//
// Вихід `run` — двійкові повідомлення (little-endian):
//   "BMV1" | u8 тип | u8 прапорці | u16 0 | u32 довжина | дані
//   'F' кадр:  u32 w, u32 h, u32 байтів у рядку, u32 srcW, u32 srcH, f32 srcFps, u64 № | пікселі BGRA
//   'S' стан:  UTF-8 JSON {"state":"starting|permission|running|nosignal|error","error":"…","mode":"…"}
//   'N' роздавання: UTF-8 JSON {"name":"МАШИНА (назва)","receivers":1,"dropped":0,"error":""}
//   'P' команда пульта NDI PTZ: UTF-8 XML як прийшов («<ntk_ptz_pan_tilt_speed pan_speed="0.3" tilt_speed="0"/>» тощо)
//   'R' стан RTSP: UTF-8 JSON {"port":8554,"viewers":1,"encoder":"hw|sw","error":""} (port 0 — вимкнено)
//   'A' звук: UTF-8 JSON {"src":"embedded","rate":48000,"pair":0,"zero":false,"error":"","peak":[дБ…],"rms":[дБ…]} — ~20/с (audio.h)
//   'L' яскравість СИРОГО кадру в зоні автофокуса: u32 w,h,x0,y0,крок,srcW,srcH,0, u64 № | w×h байтів (№ — той самий, що в 'F')
//   'E' «зір» голови: увесь СИРИЙ кадр, стиснутий до 256×128 (середнє по площі): u32 w,h,srcW,srcH, u64 № | площини Y, U, V по w×h байтів
//   'G' обробка: UTF-8 JSON {"gpu":"AMD …","ms":3.4,"noise":5.9,"nr":2,"vib":0} — раз на секунду
// stdin, по рядку: «preview 0|1» (кадри для вікна; роздавання NDI триває й без них), «width N», «denoise 0..3» (шумодав) і
// «vib −100..100» (барвистість) — діють однаково на вікно, NDI й RTSP: що видно в програмі, те й в ефірі; «raw 0|1» (у вікно —
// кадр без обробки, щоб порівняти), «luma x0 y0 x1 y1» у частках кадру або «luma 0» (зона автофокуса), «eye N» (кадри «зору», за секунду; 0 — вимкнути), «ptz 0|1» (оголошувати
// джерело PTZ-камерою), «rtsp <порт>|0» (потік RTSP); звук: «audio embedded|none|dev:<uid>», «pair N» (перший канал пари, з 0),
// «listen 0|1» (слухати на цьому Mac), «volume 0..100».
// stdin закрито (програма вийшла чи впала) — захоплення й роздавання зупиняються, процес завершується.
// Для перевірок: BMPCC_NDI_GROUPS=група — джерело NDI лише в цій групі (інші програми його не бачать).
//
// Карту DeckLink, яку вже захопила інша програма (Wirecast, OBS, Media Express), НЕ чіпаємо зовсім — ні вхід, ні
// режим. Вхід карти (HDMI/SDI) перемикається лише на час захоплення, у налаштування Desktop Video не записується.

#import <AVFoundation/AVFoundation.h>
#import <Accelerate/Accelerate.h>
#include <CoreFoundation/CoreFoundation.h>
#include <CoreGraphics/CoreGraphics.h>
#include <CoreText/CoreText.h>
#include "DeckLinkAPI.h"
#include "Processing.NDI.Lib.h"
#include "nr.h"
#include "vib.h"
#include "chain.h"
#include "audio.h"
#include "rtsp.h"
#include "faces.h"
#include <algorithm>
#include <atomic>
#include <chrono>
#include <cmath>
#include <condition_variable>
#include <deque>
#include <mutex>
#include <shared_mutex>
#include <string>
#include <thread>
#include <vector>
#include <dlfcn.h>
#include <signal.h>
#include <unistd.h>

// ---------------------------------------------------------------------------------------------------------- рядки
static std::string esc(const std::string& s) {
    std::string o;
    for (unsigned char c : s) {
        if (c == '"' || c == '\\') { o += '\\'; o += c; }
        else if (c < 0x20) { char b[8]; snprintf(b, sizeof b, "\\u%04x", c); o += b; }
        else o += c;
    }
    return o;
}
static std::string cf(CFStringRef s) {
    if (!s) return "";
    char buf[512];
    return CFStringGetCString(s, buf, sizeof buf, kCFStringEncodingUTF8) ? std::string(buf) : std::string();
}
static std::string num(double v) { char b[32]; snprintf(b, sizeof b, "%.3f", v); return b; }

// ---------------------------------------------------------------------------------------------------------- вихід
// Куди пишемо повідомлення: копія stdout. Сам stdout перенаправлено в stderr — щоб надрукована якоюсь бібліотекою
// (NDI, драйвер) стрічка не зіпсувала двійковий потік.
static int g_outFd = STDOUT_FILENO;

// Пам’ять кадрів: спільна з відеокартою, коли вона обробляє (Metal), інакше звичайна. Буфер вільний, щойно ніхто, крім пулу, його не тримає.
static Chain g_chain;
struct Blob { id<MTLBuffer> mb = nil; std::vector<uint8_t> v; uint8_t* p = nullptr; size_t cap = 0, n = 0; };
class Pool {
    std::mutex m; std::vector<std::shared_ptr<Blob>> all;
public:
    std::shared_ptr<Blob> get(size_t n) {
        std::lock_guard<std::mutex> g(m);
        for (auto& b : all) if (b.use_count() == 1 && b->cap == n) { b->n = n; return b; }
        all.erase(std::remove_if(all.begin(), all.end(), [&](const std::shared_ptr<Blob>& b) { return b.use_count() == 1 && b->cap != n; }), all.end());
        auto b = std::make_shared<Blob>();
        if (g_chain.ok()) { b->mb = g_chain.alloc(n); if (b->mb) b->p = (uint8_t*)b->mb.contents; }
        if (!b->p) { b->mb = nil; b->v.resize(n); b->p = b->v.data(); }
        b->cap = b->n = n; if (all.size() < 8) all.push_back(b);
        return b;
    }
};

class Output {
    std::mutex m; std::condition_variable cv;
    std::shared_ptr<Blob> frame; std::vector<uint8_t> luma, sight;       // лише найсвіжіші
    std::deque<std::vector<uint8_t>> statuses;
    static void writeAll(const uint8_t* p, size_t n) {
        while (n) { ssize_t w = write(g_outFd, p, n); if (w <= 0) { if (w < 0 && errno == EINTR) continue; _exit(0); } p += w; n -= (size_t)w; }
    }
public:
    static std::vector<uint8_t> header(char type, uint8_t flags, uint32_t len) {
        std::vector<uint8_t> h = {'B', 'M', 'V', '1', (uint8_t)type, flags, 0, 0};
        for (int i = 0; i < 4; i++) h.push_back((uint8_t)(len >> (8 * i)));
        return h;
    }
    void message(char type, const std::string& j) {
        std::vector<uint8_t> v = header(type, 0, (uint32_t)j.size()); v.insert(v.end(), j.begin(), j.end());
        { std::lock_guard<std::mutex> g(m); statuses.push_back(std::move(v)); }
        cv.notify_one();
    }
    void status(const std::string& state, const std::string& error = "", const std::string& mode = "") {
        message('S', "{\"state\":\"" + state + "\",\"error\":\"" + esc(error) + "\",\"mode\":\"" + esc(mode) + "\"}");
    }
    // Чи ще не забрано попередній кадр — тоді новий не перетворюємо (приймач повільний: краще пропустити, ніж відставати)
    bool pending() { std::lock_guard<std::mutex> g(m); return frame != nullptr; }
    void put(std::shared_ptr<Blob> f) { { std::lock_guard<std::mutex> g(m); frame = std::move(f); } cv.notify_one(); }
    void putLuma(std::vector<uint8_t>&& f) { { std::lock_guard<std::mutex> g(m); luma = std::move(f); } cv.notify_one(); }
    void putSight(std::vector<uint8_t>&& f) { { std::lock_guard<std::mutex> g(m); sight = std::move(f); } cv.notify_one(); }
    // Часті повідомлення (рівні звуку): приймач не встигає — нове пропускаємо, черга не росте
    void often(char type, const std::string& j) { { std::lock_guard<std::mutex> g(m); if (statuses.size() > 40) return; } message(type, j); }
    void run() {
        while (true) {
            std::deque<std::vector<uint8_t>> st; std::shared_ptr<Blob> cur; std::vector<uint8_t> lum, eye;
            {
                std::unique_lock<std::mutex> g(m);
                cv.wait(g, [&] { return frame || !luma.empty() || !sight.empty() || !statuses.empty(); });
                st.swap(statuses); cur.swap(frame); lum.swap(luma); eye.swap(sight);
            }
            for (auto& s : st) writeAll(s.data(), s.size());
            if (!lum.empty()) writeAll(lum.data(), lum.size());
            if (!eye.empty()) writeAll(eye.data(), eye.size());
            if (cur) writeAll(cur->p, cur->n);
        }
    }
    void flushStatuses() {          // перед виходом з помилкою: віддати стан, поки процес живий
        std::deque<std::vector<uint8_t>> st; { std::lock_guard<std::mutex> g(m); st.swap(statuses); }
        for (auto& s : st) writeAll(s.data(), s.size());
    }
};
static Output out;
static std::atomic<int> g_maxW{1280};
static std::atomic<bool> g_preview{true};        // чи потрібні кадри для вікна (на інших вкладках — ні; роздавання триває)
static std::atomic<uint64_t> g_frameNo{0};
static std::atomic<int> g_eye{0};                // «зір» голови: скільки дрібних кадрів за секунду потрібно програмі (0 — не треба)
static std::atomic<long long> g_lastFrameMs{0};
static long long nowMs() { return std::chrono::duration_cast<std::chrono::milliseconds>(std::chrono::steady_clock::now().time_since_epoch()).count(); }

// Повідомлення 'F': заголовок (12) + опис (32) + пікселі BGRA. Розмір — не більший за g_maxW, пропорції ті самі, сторони парні.
static const size_t F_AT = 44;
static Pool g_frames;
static bool viewSize(int sw, int sh, int& w, int& h) {
    const int maxW = g_maxW; const double k = sw > maxW ? (double)maxW / sw : 1.0;
    w = ((int)(sw * k + 0.5)) & ~1; h = ((int)(sh * k + 0.5)) & ~1; return w >= 2 && h >= 2;
}
static std::shared_ptr<Blob> viewFrame(int w, int h, int sw, int sh, double fps, uint64_t no) {
    const uint32_t row = (uint32_t)w * 4, body = 32 + row * h;
    std::shared_ptr<Blob> b = g_frames.get(F_AT + (size_t)row * h);
    const std::vector<uint8_t> hd = Output::header('F', 0, body); memcpy(b->p, hd.data(), 12);
    const uint32_t u[5] = {(uint32_t)w, (uint32_t)h, row, (uint32_t)sw, (uint32_t)sh}; memcpy(b->p + 12, u, 20);
    const float f = (float)fps; memcpy(b->p + 32, &f, 4); memcpy(b->p + 36, &no, 8);
    return b;
}

// ------------------------------------------------------------------------------------------------ NDI: бібліотека
// Джерела NDI (вихід Wirecast, OBS, vMix, камери з NDI) приймає бібліотека NDI, встановлена в системі (NDI Tools чи NDI
// Runtime); у програму її не вкладаємо. На відміну від карти DeckLink, одне джерело NDI можуть приймати кілька програм
// одразу — тож картинку видно й тоді, коли саму камеру тримає Wirecast.
static const NDIlib_v6* ndiLib() {
    static const NDIlib_v6* lib = []() -> const NDIlib_v6* {
        std::vector<std::string> paths;
        if (const char* dir = getenv("NDI_RUNTIME_DIR_V6")) paths.push_back(std::string(dir) + "/libndi.dylib");
        paths.push_back("/usr/local/lib/libndi.dylib");
        for (auto& p : paths) {
            void* h = dlopen(p.c_str(), RTLD_NOW | RTLD_LOCAL); if (!h) continue;
            // таблиця функцій лише доповнюється в кінці: бібліотека 6.1 віддає її як v5 — нам вистачає старих функцій
            auto load = (const NDIlib_v6* (*)())dlsym(h, "NDIlib_v6_load");
            if (!load) load = (const NDIlib_v6* (*)())dlsym(h, "NDIlib_v5_load");
            if (!load) { dlclose(h); continue; }
            const NDIlib_v6* l = load();
            if (l && l->initialize()) return l;
        }
        return nullptr;
    }();
    return lib;
}

// -------------------------------------------------------------------------------------------- роздавання (сплиттер)
// Вхід карти DeckLink дістається лише одній програмі (документація SDK, IDeckLinkInput::EnableVideoInput), тож ділити
// сигнал може тільки той, хто карту тримає: з ключем --share кадр (повний, не зменшений для вікна) і звук карти йдуть
// далі джерелом NDI — Wirecast, OBS, vMix беруть його одночасно з нашим переглядом. Кадри приходять з потоку обробки (Pipeline).
static std::atomic<int> g_nr{0};                              // шумодав: 0 — вимкнено, 1…3 (команда «denoise N»)
static std::atomic<int> g_vib{0};                             // барвистість −100…100 (команда «vib N»)
static std::atomic<bool> g_raw{false};                        // у вікно — кадр без обробки («raw 1»); ефіру не стосується
static std::atomic<bool> g_ptz{false};                        // джерело NDI оголошує себе PTZ-камерою й передає команди пульта («--ptz», команда «ptz 0|1»)

// Що саме пульт бачить у джерела: ntk_ptz — «керується PTZ» (приймач NDI тоді дозволяє recv_ptz_*), ntk_exposure_v2 —
// розуміє витримку/підсилення окремо. Перевірено петлею на бібліотеці NDI 6.1.1 (06.12.2026): без ntk_ptz recv_ptz_is_supported = 0.
static char g_ptzCaps[] = "<ndi_capabilities ntk_ptz=\"true\" ntk_exposure_v2=\"true\"/>";

// RTSP (rtsp.h): картинка для монітора пульта. Кадри бере там же, де й NDI (Pipeline), тому однаково працює з
// картою, камерою, джерелом NDI, тестовою таблицею й заставкою, і завжди такі самі, як в ефірі.
static RtspServer g_rtsp;
static std::mutex g_rtspReportM;
static void rtspReport(const std::string& error = "") {
    std::lock_guard<std::mutex> g(g_rtspReportM);
    out.message('R', "{\"port\":" + std::to_string(g_rtsp.running() ? g_rtsp.listenPort() : 0) + ",\"viewers\":" + std::to_string(g_rtsp.viewers()) +
                     ",\"encoder\":\"" + g_rtsp.encoderName() + "\",\"error\":\"" + error + "\"}");
}
static void setRtsp(int port) {
    static id<NSObject> awake = nil;                          // без вікна й без NDI macOS могла б «присипляти» захоплення
    if (g_rtsp.running() && g_rtsp.listenPort() == port) { rtspReport(); return; }
    g_rtsp.stop();
    if (awake) { [[NSProcessInfo processInfo] endActivity:awake]; awake = nil; }
    if (port <= 0 || port > 65535) { rtspReport(); return; }
    g_rtsp.onState = [](int, const std::string& e) { rtspReport(e); };
    std::string err;
    if (!g_rtsp.start(port, err)) { rtspReport(err); return; }
    awake = [[NSProcessInfo processInfo] beginActivityWithOptions:NSActivityUserInitiated | NSActivityLatencyCritical reason:@"RTSP output"];
    rtspReport();
}

class Share {
    const NDIlib_v6* L = nullptr;
    NDIlib_send_instance_t snd = nullptr;
    std::shared_mutex life;                                   // надсилають спільно, закриває — сам один
    std::shared_ptr<Blob> held;                               // кадр, який NDI ще стискає (send_send_video_async_v2): пам’ять чіпати не можна
    std::atomic<bool> live{false};
    std::string wanted, full; uint32_t waits = 0;
    id<NSObject> awake = nil;                                 // щоб macOS не «присипляла» роздавання без вікна на екрані
    static void report(const std::string& name, int receivers, uint64_t lost, const char* error) {
        out.message('N', "{\"name\":\"" + esc(name) + "\",\"receivers\":" + std::to_string(receivers) + ",\"dropped\":" + std::to_string(lost) + ",\"error\":\"" + error + "\"}");
    }
    // Можливості джерела для приймачів: PTZ-камера чи звичайне джерело. Усім, хто вже підключений, нове значення йде одразу
    // (документація send_add_connection_metadata), новим — при підключенні.
    void applyPtz() {
        std::shared_lock<std::shared_mutex> g(life);
        if (!snd) return;
        L->send_clear_connection_metadata(snd);
        if (g_ptz) { NDIlib_metadata_frame_t m; m.length = (int)sizeof g_ptzCaps; m.timecode = 0; m.p_data = g_ptzCaps; L->send_add_connection_metadata(snd, &m); }
    }
    // Команди пульта (recv_ptz_*) приходять до відправника метаданими XML: віддаємо програмі як є, розбирає вона.
    void metaLoop() {
        while (live) {
            std::shared_lock<std::shared_mutex> g(life);
            if (!snd) break;
            NDIlib_metadata_frame_t md;
            if (L->send_capture(snd, &md, 300) == NDIlib_frame_type_metadata) {
                if (md.p_data && g_ptz) {
                    const std::string x(md.p_data);
                    if (x.size() < 4096 && x.compare(0, 8, "<ntk_ptz") == 0) out.message('P', x);
                }
                L->send_free_metadata(snd, &md);
            }
        }
    }
    void countLoop() {                                        // скільки програм приймають — раз на секунду, коли змінилося
        std::string last;
        while (live) {
            int n = 0;
            { std::shared_lock<std::shared_mutex> g(life); if (snd) n = L->send_get_no_connections(snd, 0); }
            std::string now = std::to_string(n) + "/" + std::to_string(dropped.load());
            if (now != last) { last = now; report(full, n, dropped, ""); }
            std::this_thread::sleep_for(std::chrono::seconds(1));
        }
    }
public:
    std::atomic<uint64_t> dropped{0};
    void want(const std::string& name) { wanted = name; }
    bool active() const { return live; }
    // Викликають, щойно пристрій справді наш: якщо він зайнятий, джерело в мережі не з’являється.
    void start() {
        if (wanted.empty() || live) return;
        L = ndiLib();
        if (!L) { report("", 0, 0, "ndilib"); return; }
        NDIlib_send_create_t sc; sc.p_ndi_name = wanted.c_str(); sc.clock_video = false; sc.clock_audio = false;   // темп задає захоплення
        static std::string groups; if (const char* g = getenv("BMPCC_NDI_GROUPS")) { groups = g; sc.p_groups = groups.c_str(); }   // лише для перевірок
        snd = L->send_create(&sc);
        if (!snd) { report("", 0, 0, "share"); return; }
        applyPtz();
        const NDIlib_source_t* me = L->send_get_source_name(snd);
        full = me && me->p_ndi_name ? me->p_ndi_name : wanted;
        awake = [[NSProcessInfo processInfo] beginActivityWithOptions:NSActivityUserInitiated | NSActivityLatencyCritical reason:@"NDI output"];
        live = true;
        std::thread([this] { countLoop(); }).detach();
        std::thread([this] { metaLoop(); }).detach();
    }
    void setPtz(bool on) { g_ptz = on; if (live) applyPtz(); }
    /** Чи віддавати черговий кадр (питати рівно раз на кадр): приймачі є — кожен, нікого — два на секунду, щоб той, хто
     *  під’єднається, одразу мав картинку. Стискання NDI коштує 14 % ядра на 1080p30 і без приймачів (23.12.2026). */
    bool due() {
        if (!live) return false;
        std::shared_lock<std::shared_mutex> g(life); if (!snd) return false;
        if (L->send_get_no_connections(snd, 0) > 0) { waits = 0; return true; }
        return waits++ % 15 == 0;
    }
    /** Кадр в ефір. NDI стискає його у своєму потоці, поки ми готуємо наступний; keep тримає пам’ять до наступного виклику. */
    void video(const std::shared_ptr<Blob>& keep, int w, int h, int stride, int fpsN, int fpsD, NDIlib_FourCC_video_type_e kind, bool fields) {
        NDIlib_video_frame_v2_t v;
        v.xres = w; v.yres = h; v.FourCC = kind; v.frame_rate_N = fpsN; v.frame_rate_D = fpsD;
        v.frame_format_type = fields ? NDIlib_frame_format_type_interleaved : NDIlib_frame_format_type_progressive;
        v.timecode = NDIlib_send_timecode_synthesize; v.p_data = keep->p; v.line_stride_in_bytes = stride;
        std::shared_lock<std::shared_mutex> g(life); if (!snd) return;
        L->send_send_video_async_v2(snd, &v); held = keep;
    }
    // Звук: канали float окремо, повна шкала = 1.0; рівень не міняємо (гучність — у налаштуваннях камери).
    void audio(const float* planar, int samples, int channels, int rate) {
        if (!live || !planar || samples <= 0) return;
        NDIlib_audio_frame_v3_t a;
        a.sample_rate = rate; a.no_channels = channels; a.no_samples = samples; a.timecode = NDIlib_send_timecode_synthesize;
        a.FourCC = NDIlib_FourCC_audio_type_FLTP; a.p_data = (uint8_t*)planar; a.channel_stride_in_bytes = samples * 4;
        std::shared_lock<std::shared_mutex> g(life); if (snd) L->send_send_audio_v3(snd, &a);
    }
    void stop() { live = false; std::unique_lock<std::shared_mutex> g(life); if (snd) { L->send_send_video_async_v2(snd, nullptr); L->send_destroy(snd); snd = nullptr; } held = nullptr; }
};
static Share g_share;

// ---------------------------------------------------------------------------------------------------------- обробка кадру
// Кожен захоплений кадр копіюється сюди (захоплення не чекає), а свій потік робить із нього все одразу: шумодав і барвистість —
// на відеокарті (chain.h) — і з ТОГО САМОГО результату сигнал в ефір (NDI), картинку вікна й потік для пульта. Немає Metal —
// ті самі кроки на процесорі (nr.h, vib.h). Черга на два кадри: не встигаємо — пропускаємо найстаріший.
// Автофокусу потрібен шум таким, як є (він порівнює сусідні кадри), тому його зона вирізається із СИРОГО кадру.
class Pipeline {
public:
    enum Kind { UYVY, BGRA };
    void push(const void* px, int w, int h, int stride, int fpsN, int fpsD, double fps, Kind kind, bool fields) {
        if (!px || w < 16 || h < 16 || stride < w * (kind == UYVY ? 2 : 4)) return;
        g_lastFrameMs = nowMs();
        const bool view = g_preview && !(fps > 45 && (++half & 1));            // 50/60p: у вікно — кожен другий кадр (для перегляду досить)
        const int hz = g_eye; const bool eye = hz > 0 && g_lastFrameMs - eyeMs >= 1000 / hz - 8;
        const bool rest = !g_share.active() && !g_rtsp.wantsFrame() && !view;
        if (rest) idle = true;
        if (rest && !eye) return;
        if (eye) eyeMs = g_lastFrameMs;
        auto s = std::make_shared<Slot>(); s->b = pool.get((size_t)stride * h); s->w = w; s->h = h; s->stride = stride; s->fpsN = fpsN; s->fpsD = fpsD; s->fps = fps;
        s->kind = kind; s->fields = fields; s->view = view; s->eye = eye; s->no = ++g_frameNo;
        memcpy(s->b->p, px, (size_t)stride * h);
        {
            std::lock_guard<std::mutex> g(m);
            if (!started) { started = true; std::thread([this] { loop(); }).detach(); }
            if (queue.size() >= 2) { queue.pop_front(); if (g_share.active()) ++g_share.dropped; }
            queue.push_back(std::move(s));
        }
        cv.notify_one();
    }
    void lumaRegion(float x0, float y0, float x1, float y1) { std::lock_guard<std::mutex> g(lm); lr[0] = x0; lr[1] = y0; lr[2] = x1; lr[3] = y1; }
private:
    struct Slot { std::shared_ptr<Blob> b; int w, h, stride, fpsN, fpsD; double fps; Kind kind; bool fields, view, eye; uint64_t no; };
    std::mutex m, lm; std::condition_variable cv; std::deque<std::shared_ptr<Slot>> queue; bool started = false; std::atomic<bool> idle{false}; uint32_t half = 0; long long eyeMs = 0;
    Pool pool, outs, nvs; NoiseReducer nr; float lr[4] = {0, 0, 0, 0}; std::vector<uint8_t> bgra; long long toldMs = 0; double msAcc = 0; int msN = 0;
    vImage_YpCbCrToARGB conv709{}, conv601{}; bool conv = false;

    void loop() {
        pthread_set_qos_class_self_np(QOS_CLASS_USER_INITIATED, 0);
        while (true) {
            std::shared_ptr<Slot> s;
            { std::unique_lock<std::mutex> g(m); cv.wait(g, [&] { return !queue.empty(); }); s = std::move(queue.front()); queue.pop_front(); }
            @autoreleasepool { one(*s); }
        }
    }
    void one(Slot& s) {
        if (s.view) lumaOut(s);
        if (s.eye) eyeOut(s);
        const int nl = g_nr, vib = g_vib; const bool work = nl > 0 || vib != 0, air = g_share.due(), rt = g_rtsp.wantsFrame(), raw = g_raw && work;
        int pw = 0, ph = 0; const bool view = s.view && g_preview && !out.pending() && viewSize(s.w, s.h, pw, ph);
        if (!air && !rt && !view) return;
        if (idle.exchange(false)) { g_chain.forget(); nr.reset(); }              // після перерви попередній кадр уже нічого не вартий
        const auto t0 = std::chrono::steady_clock::now();
        std::shared_ptr<Blob> pv = view ? viewFrame(pw, ph, s.w, s.h, s.fps, s.no) : nullptr, ob, nv;
        bool ok = false;
        if (g_chain.ok() && s.b->mb && (!pv || pv->mb)) {
            Chain::Job j; j.in = s.b->mb; j.w = s.w; j.h = s.h; j.stride = s.stride; j.uyvy = s.kind == UYVY; j.nr = nl; j.vib = vib; j.fields = s.fields; j.preRaw = raw;
            if (pv) { j.pre = pv->mb; j.preAt = F_AT; j.pw = pw; j.ph = ph; }
            if (air && work) { ob = outs.get((size_t)(s.w & ~1) * 2 * s.h); j.out = ob->mb; j.outStride = (s.w & ~1) * 2; }
            if (rt) { nv = nvs.get((size_t)RtspServer::W * RtspServer::H * 3 / 2); j.nv = nv->mb; }
            ok = (!ob || ob->mb) && (!nv || nv->mb) && ((!work && !view && !rt) || g_chain.run(j));
            if (ok) {
                if (pv) out.put(pv);
                if (rt) g_rtsp.feed(nv->p, RtspServer::W, RtspServer::H, RtspServer::W, RtspServer::NV12);
                if (ob) g_share.video(ob, s.w & ~1, s.h, (s.w & ~1) * 2, s.fpsN, s.fpsD, NDIlib_FourCC_video_type_UYVY, s.fields);
            }
        }
        if (!ok) {                                                               // процесор: кадр правиться на місці
            const bool u = s.kind == UYVY;
            if (pv && raw) { cpuView(s, *pv, pw, ph); out.put(pv); }
            if (nl > 0 || nr.active()) nr.apply(s.b->p, s.w, s.h, s.stride, u ? NoiseReducer::UYVY : NoiseReducer::BGRA, nl);
            vibrance(s.b->p, s.w, s.h, s.stride, u, vib);
            if (pv && !raw) { cpuView(s, *pv, pw, ph); out.put(pv); }
            if (rt) g_rtsp.feed(s.b->p, s.w, s.h, s.stride, u ? RtspServer::UYVY : RtspServer::BGRA);
        }
        if (air && !(ok && ob)) g_share.video(s.b, s.w, s.h, s.stride, s.fpsN, s.fpsD, s.kind == UYVY ? NDIlib_FourCC_video_type_UYVY : NDIlib_FourCC_video_type_BGRX, s.fields);
        msAcc += std::chrono::duration<double, std::milli>(std::chrono::steady_clock::now() - t0).count(); msN++;
        if (nowMs() - toldMs > 1000) {
            toldMs = nowMs(); char b[120]; snprintf(b, sizeof b, "\",\"ms\":%.1f,\"noise\":%.1f,\"nr\":%d,\"vib\":%d}", msAcc / msN, ok ? g_chain.noise : (float)nr.lastSigma, nl, vib); msAcc = 0; msN = 0;
            out.often('G', "{\"gpu\":\"" + (ok ? esc(g_chain.name) : std::string()) + b);
        }
    }
    // «Зір» голови: де вона стоїть, програма впізнає за картинкою — досить дрібного кадру, зате без шуму (середнє ~30 пікселів).
    void eyeOut(const Slot& s) {
        const int W = 256, H = 128; if (s.w < W || s.h < H) return;
        std::vector<uint8_t> v = Output::header('E', 0, 24 + W * H * 3); const size_t at = v.size(); v.resize(at + 24 + (size_t)W * H * 3);
        const uint32_t u[4] = {(uint32_t)W, (uint32_t)H, (uint32_t)s.w, (uint32_t)s.h}; memcpy(&v[at], u, 16); memcpy(&v[at + 16], &s.no, 8);
        uint8_t *Y = &v[at + 24], *U = Y + W * H, *V = U + W * H; const int step = std::max(1, s.h / 540), pairs = s.w / 2;
        int edge[W + 1]; for (int i = 0; i <= W; i++) edge[i] = (int)((long long)i * pairs / W);
        for (int j = 0; j < H; j++) {
            const int y0 = (int)((long long)j * s.h / H), y1 = std::max(y0 + 1, (int)((long long)(j + 1) * s.h / H));
            uint32_t a[W] = {}, b[W] = {}, c[W] = {}; int rows = 0;
            for (int y = y0; y < y1; y += step, rows++) {
                const uint8_t* q = s.b->p + (size_t)y * s.stride;
                if (s.kind == UYVY) for (int i = 0; i < W; i++) { uint32_t l = 0, cb = 0, cr = 0; for (int x = edge[i]; x < edge[i + 1]; x++) { const uint8_t* o = q + 4 * x; cb += o[0]; l += o[1] + o[3]; cr += o[2]; } a[i] += l; b[i] += cb; c[i] += cr; }
                else for (int i = 0; i < W; i++) { uint32_t bl = 0, gr = 0, rd = 0; for (int x = edge[i]; x < edge[i + 1]; x++) { const uint8_t* o = q + 8 * x; bl += o[0]; gr += o[1]; rd += o[2]; } a[i] += bl; b[i] += gr; c[i] += rd; }
            }
            for (int i = 0; i < W; i++) {
                const float n = (float)(rows * std::max(1, edge[i + 1] - edge[i]));
                if (s.kind == UYVY) { Y[j * W + i] = (uint8_t)(a[i] / (2 * n) + 0.5f); U[j * W + i] = (uint8_t)(b[i] / n + 0.5f); V[j * W + i] = (uint8_t)(c[i] / n + 0.5f); }
                else { const float bl = a[i] / n, gr = b[i] / n, rd = c[i] / n, l = 0.2126f * rd + 0.7152f * gr + 0.0722f * bl;
                    Y[j * W + i] = (uint8_t)(16.5f + l * 219 / 255); U[j * W + i] = (uint8_t)(128.5f + (bl - l) / 1.8556f * 224 / 255); V[j * W + i] = (uint8_t)(128.5f + (rd - l) / 1.5748f * 224 / 255); }
            }
        }
        out.putSight(std::move(v));
    }
    void lumaOut(const Slot& s) {
        float r[4]; { std::lock_guard<std::mutex> g(lm); memcpy(r, lr, sizeof r); }
        if (!(r[2] > r[0] && r[3] > r[1])) return;
        const int st = s.w > 2400 ? 2 : 1, x0 = std::max(0, (int)(r[0] * s.w)) & ~1, y0 = std::max(0, (int)(r[1] * s.h)) & ~1, x1 = std::min(s.w, (int)std::ceil(r[2] * s.w)), y1 = std::min(s.h, (int)std::ceil(r[3] * s.h));
        const int w = (x1 - x0) / st, h = (y1 - y0) / st; if (w < 16 || h < 16) return;
        std::vector<uint8_t> v = Output::header('L', 0, (uint32_t)(40 + w * h)); const size_t at = v.size(); v.resize(at + 40 + (size_t)w * h);
        const uint32_t u[8] = {(uint32_t)w, (uint32_t)h, (uint32_t)x0, (uint32_t)y0, (uint32_t)st, (uint32_t)s.w, (uint32_t)s.h, 0}; memcpy(&v[at], u, 32); memcpy(&v[at + 32], &s.no, 8);
        uint8_t* d = &v[at + 40]; const int bp = s.kind == UYVY ? 2 : 4;
        for (int y = 0; y < h; y++, d += w) {
            const uint8_t* a = s.b->p + (size_t)(y0 + y * st) * s.stride + (size_t)x0 * bp; const uint8_t* c = a + (st - 1) * s.stride;
            if (s.kind == UYVY) { if (st == 1) for (int x = 0; x < w; x++) d[x] = a[2 * x + 1]; else for (int x = 0; x < w; x++) d[x] = (uint8_t)((a[4 * x + 1] + a[4 * x + 3] + c[4 * x + 1] + c[4 * x + 3] + 2) >> 2); }
            else { const int k = 4 * st; for (int x = 0; x < w; x++) d[x] = (uint8_t)((54 * a[k * x + 2] + 183 * a[k * x + 1] + 19 * a[k * x]) >> 8); }
        }
        out.putLuma(std::move(v));
    }
    // vImage — лише в один потік (kvImageDoNotTile): сам він ділить кожен кадр на всі потоки процесора, і на 36-потоковій
    // машині це в рази більше роботи заради зайвих мілісекунд (стенд 04.12.2026, 1080p30: 4,5 ядра проти 0,5; кадр 7 і 17 мс).
    void cpuView(const Slot& s, Blob& f, int w, int h) {
        if (!conv) {
            conv = true; vImage_YpCbCrPixelRange range = {16, 128, 235, 240, 255, 0, 255, 1};
            vImageConvert_YpCbCrToARGB_GenerateConversion(kvImage_YpCbCrToARGBMatrix_ITU_R_709_2, &range, &conv709, kvImage422CbYpCrYp8, kvImageARGB8888, kvImageNoFlags);
            vImageConvert_YpCbCrToARGB_GenerateConversion(kvImage_YpCbCrToARGBMatrix_ITU_R_601_4, &range, &conv601, kvImage422CbYpCrYp8, kvImageARGB8888, kvImageNoFlags);
        }
        vImage_Buffer a = {s.b->p, (vImagePixelCount)s.h, (vImagePixelCount)s.w, (size_t)s.stride}, d = {f.p + F_AT, (vImagePixelCount)h, (vImagePixelCount)w, (size_t)w * 4};
        if (s.kind == UYVY) {
            bgra.resize((size_t)s.w * s.h * 4); vImage_Buffer t = {bgra.data(), (vImagePixelCount)s.h, (vImagePixelCount)s.w, (size_t)s.w * 4}; const uint8_t perm[4] = {3, 2, 1, 0};
            vImageConvert_422CbYpCrYp8ToARGB8888(&a, &t, s.h > 576 ? &conv709 : &conv601, perm, 255, kvImageDoNotTile); a = t;
        }
        if (w == s.w && h == s.h) for (int y = 0; y < h; y++) memcpy(f.p + F_AT + (size_t)y * w * 4, (uint8_t*)a.data + (size_t)y * a.rowBytes, (size_t)w * 4);
        else vImageScale_ARGB8888(&a, &d, nullptr, kvImageDoNotTile);
        vImageOverwriteChannelsWithScalar_ARGB8888(255, &d, &d, 0x1, kvImageDoNotTile);      // BGRX, прозорість програмної картинки — непрозоро
    }
};
static Pipeline g_pipe;

// Частота кадрів дробом для NDI: 29.97 → 30000/1001.
static void rational(double fps, int& n, int& d) {
    double up = fps * 1.001;
    if (std::fabs(fps - std::round(fps)) > 0.01 && std::fabs(up - std::round(up)) < 0.005) { n = (int)std::round(up) * 1000; d = 1001; }
    else { n = (int)std::round(fps * 1000); d = 1000; }
}

// ---------------------------------------------------------------------------------------------------------- DeckLink
struct Conn { int64_t bit; const char* name; };
static const Conn CONNS[] = {{bmdVideoConnectionHDMI, "HDMI"}, {bmdVideoConnectionSDI, "SDI"}, {bmdVideoConnectionOpticalSDI, "Optical SDI"},
                             {bmdVideoConnectionComponent, "Component"}, {bmdVideoConnectionComposite, "Composite"}, {bmdVideoConnectionSVideo, "S-Video"}};

struct DLDev { IDeckLink* dl; std::string name, key; int64_t conns; bool detect, busy; int64_t duplex, busyBits; };

static int64_t attrInt(IDeckLinkProfileAttributes* a, BMDDeckLinkAttributeID id, int64_t def) { int64_t v = 0; return a && a->GetInt(id, &v) == S_OK ? v : def; }

static std::vector<DLDev> deckLinks() {
    std::vector<DLDev> r;
    IDeckLinkIterator* it = CreateDeckLinkIteratorInstance();           // немає Desktop Video — nullptr
    if (!it) return r;
    IDeckLink* dl = nullptr; int index = 0;
    while (it->Next(&dl) == S_OK) {
        IDeckLinkProfileAttributes* a = nullptr; dl->QueryInterface(IID_IDeckLinkProfileAttributes, (void**)&a);
        int64_t io = attrInt(a, BMDDeckLinkVideoIOSupport, 0), duplex = attrInt(a, BMDDeckLinkDuplex, bmdDuplexFull);
        if ((io & bmdDeviceSupportsCapture) && duplex != bmdDuplexInactive) {
            CFStringRef n = nullptr; dl->GetDisplayName(&n);
            int64_t pid = attrInt(a, BMDDeckLinkPersistentID, 0), topo = attrInt(a, BMDDeckLinkTopologicalID, 0);
            char key[40];
            if (pid) snprintf(key, sizeof key, "p%llx", (long long)pid); else if (topo) snprintf(key, sizeof key, "t%llx", (long long)topo); else snprintf(key, sizeof key, "i%d", index);
            bool detect = false; if (a) { bool f = false; if (a->GetFlag(BMDDeckLinkSupportsInputFormatDetection, &f) == S_OK) detect = f; }
            int64_t bits = 0; IDeckLinkStatus* st = nullptr;
            if (dl->QueryInterface(IID_IDeckLinkStatus, (void**)&st) == S_OK) { int64_t b = 0; if (st->GetInt(bmdDeckLinkStatusBusy, &b) == S_OK) bits = b; st->Release(); }
            // зайнята: інша програма захоплює; а в напівдуплексної карти — і коли вона видає зображення (вхід і вихід — одне)
            bool busy = (bits & bmdDeviceCaptureBusy) || (duplex == bmdDuplexHalf && (bits & bmdDevicePlaybackBusy));
            r.push_back({dl, cf(n), key, attrInt(a, BMDDeckLinkVideoInputConnections, 0), detect, busy, duplex, bits});
            if (n) CFRelease(n);
        } else dl->Release();
        if (a) a->Release();
        index++;
    }
    it->Release();
    return r;
}

struct Mode { BMDDisplayMode id; std::string label; long w, h; double fps; int fpsN, fpsD; bool fields; };
static int g_audioCh = 2;                            // скільки каналів звуку віддає карта (2, 8 чи 16)

static Mode modeInfo(IDeckLinkDisplayMode* m) {
    CFStringRef n = nullptr; m->GetName(&n);
    BMDTimeValue dur = 0; BMDTimeScale sc = 0; double fps = 0; if (m->GetFrameRate(&dur, &sc) == S_OK && dur) fps = (double)sc / dur;
    BMDFieldDominance dom = m->GetFieldDominance();
    Mode r = {m->GetDisplayMode(), cf(n), m->GetWidth(), m->GetHeight(), fps, dur ? (int)sc : 25, dur ? (int)dur : 1,
              dom == bmdLowerFieldFirst || dom == bmdUpperFieldFirst};
    if (n) CFRelease(n);
    return r;
}
static std::vector<Mode> modesOf(IDeckLinkInput* in) {
    std::vector<Mode> r; IDeckLinkDisplayModeIterator* it = nullptr;
    if (in->GetDisplayModeIterator(&it) != S_OK) return r;
    IDeckLinkDisplayMode* m = nullptr;
    while (it->Next(&m) == S_OK) { Mode i = modeInfo(m); if (i.w <= 4096) r.push_back(i); m->Release(); }
    it->Release();
    return r;
}

class DLCapture : public IDeckLinkInputCallback {
    std::atomic<int> refs{1};
    std::string state;
    std::mutex sm;
    void say(const std::string& s, const std::string& mode) { std::lock_guard<std::mutex> g(sm); if (s + mode != state) { state = s + mode; out.status(s, "", mode); } }
public:
    IDeckLinkInput* in = nullptr;
    bool detect = false;
    std::string modeName;
    double fps = 25; int fpsN = 25, fpsD = 1; bool fields = false;
    void use(const Mode& m) { modeName = m.label; fps = m.fps; fpsN = m.fpsN; fpsD = m.fpsD; fields = m.fields; }
    BMDDisplayMode curMode = 0; BMDPixelFormat curPf = bmdFormat8BitYUV;          // що ввімкнено зараз
    std::atomic<long long> signalMs{0};
    HRESULT STDMETHODCALLTYPE QueryInterface(REFIID iid, LPVOID* ppv) override {
        CFUUIDBytes unk = CFUUIDGetUUIDBytes(IUnknownUUID);
        if (!memcmp(&iid, &unk, sizeof iid) || !memcmp(&iid, &IID_IDeckLinkInputCallback, sizeof iid)) { *ppv = this; AddRef(); return S_OK; }
        *ppv = nullptr; return E_NOINTERFACE;
    }
    ULONG STDMETHODCALLTYPE AddRef() override { return ++refs; }
    ULONG STDMETHODCALLTYPE Release() override { return --refs; }
    HRESULT STDMETHODCALLTYPE VideoInputFormatChanged(BMDVideoInputFormatChangedEvents ev, IDeckLinkDisplayMode* m, BMDDetectedVideoInputFormatFlags f) override {
        Mode i = modeInfo(m);
        BMDPixelFormat pf = (f & bmdDetectedVideoInputRGB444) ? bmdFormat8BitBGRA : bmdFormat8BitYUV;
        // 10-бітний сигнал карта повідомляє «зміною кольору» знову й знову: перезапуск лише коли формат справді інший,
        // інакше кожен перезапуск губить кадри (13–14 замість 30 к/с на 1080p30 — виміряно 04.12.2026)
        if (i.id == curMode && pf == curPf) return S_OK;
        curMode = i.id; curPf = pf;
        in->PauseStreams();
        in->EnableVideoInput(i.id, pf, bmdVideoInputEnableFormatDetection);
        in->FlushStreams();
        in->StartStreams();
        use(i);
        return S_OK;
    }
    HRESULT STDMETHODCALLTYPE VideoInputFrameArrived(IDeckLinkVideoInputFrame* f, IDeckLinkAudioInputPacket* a) override {
        if (a && g_audio.embedded()) { void* s = nullptr; if (a->GetBytes(&s) == S_OK) g_audio.int32((const int32_t*)s, (int)a->GetSampleFrameCount(), g_audioCh, 48000); }
        if (!f) return S_OK;
        if (f->GetFlags() & bmdFrameHasNoInputSource) { if (nowMs() - signalMs > 500) say("nosignal", detect ? "" : modeName); return S_OK; }
        signalMs = nowMs();
        say("running", modeName);
        void* bytes = nullptr; if (f->GetBytes(&bytes) != S_OK || !bytes) return S_OK;
        long w = f->GetWidth(), h = f->GetHeight(), rb = f->GetRowBytes();
        BMDPixelFormat got = f->GetPixelFormat();
        if (got == bmdFormat8BitYUV || got == bmdFormat8BitBGRA)
            g_pipe.push(bytes, (int)w, (int)h, (int)rb, fpsN, fpsD, fps, got == bmdFormat8BitYUV ? Pipeline::UYVY : Pipeline::BGRA, fields);
        return S_OK;
    }
    void announce(const std::string& s) { say(s, modeName); }
};

// Пам’ять, у яку карта пише кадри. Драйвер готує її для кожного кадру сторінку за сторінкою: зі звичайними, по 4 КБ, це майже
// третина ядра процесора на 1080p30, зі сторінками по 2 МБ — 3,5 % (виміряно 23.12.2026, DeckLink SDI 4K). На Apple Silicon
// таких сторінок немає — там лишається пам’ять самого драйвера. Не дала система великих — звичайна.
#ifdef __x86_64__
class DLMemory : public IDeckLinkMemoryAllocator {
    static const size_t BIG = 2u << 20, MOST = 16;                 // карта просить 65 буферів — досить і 8 (у 4K це 17 МБ на кадр)
    struct Buf { void* p; uint32_t n; bool big, busy; };
    std::mutex m; std::vector<Buf> all; std::atomic<int> refs{1};
    static void drop(const Buf& b) { if (b.big) vm_deallocate(mach_task_self(), (vm_address_t)b.p, (b.n + BIG - 1) & ~(BIG - 1)); else free(b.p); }
public:
    HRESULT STDMETHODCALLTYPE QueryInterface(REFIID i, LPVOID* o) override {
        CFUUIDBytes unk = CFUUIDGetUUIDBytes(IUnknownUUID);
        if (!memcmp(&i, &unk, sizeof i) || !memcmp(&i, &IID_IDeckLinkMemoryAllocator, sizeof i)) { *o = this; AddRef(); return S_OK; }
        *o = nullptr; return E_NOINTERFACE;
    }
    ULONG STDMETHODCALLTYPE AddRef() override { return ++refs; }
    ULONG STDMETHODCALLTYPE Release() override { return --refs; }        // живе до виходу з процесу
    HRESULT STDMETHODCALLTYPE Commit() override { return S_OK; }
    HRESULT STDMETHODCALLTYPE Decommit() override { return S_OK; }
    HRESULT STDMETHODCALLTYPE AllocateBuffer(uint32_t n, void** o) override {
        std::lock_guard<std::mutex> g(m); size_t same = 0;
        for (auto& b : all) { if (b.n == n) same++; if (!b.busy && b.n == n) { b.busy = true; *o = b.p; return S_OK; } }
        for (size_t i = 0; i < all.size();) if (!all[i].busy && all[i].n != n) { drop(all[i]); all.erase(all.begin() + i); } else i++;      // режим змінився
        if (same >= MOST) { *o = nullptr; return E_OUTOFMEMORY; }        // карта обійдеться тими, що вже має
        Buf b{nullptr, n, true, true}; vm_address_t a = 0;
        if (vm_allocate(mach_task_self(), &a, (n + BIG - 1) & ~(BIG - 1), VM_FLAGS_ANYWHERE | VM_FLAGS_SUPERPAGE_SIZE_2MB) == KERN_SUCCESS) b.p = (void*)a;
        else { b.big = false; if (posix_memalign(&b.p, 16384, n)) { *o = nullptr; return E_OUTOFMEMORY; } }
        all.push_back(b); *o = b.p; return S_OK;
    }
    HRESULT STDMETHODCALLTYPE ReleaseBuffer(void* p) override { std::lock_guard<std::mutex> g(m); for (auto& b : all) if (b.p == p) b.busy = false; return S_OK; }
};
#endif

static DLCapture* g_dl = nullptr;
static void dlStop() { if (g_dl && g_dl->in) { g_dl->in->StopStreams(); g_dl->in->SetCallback(nullptr); g_dl->in->DisableVideoInput(); g_dl->in->DisableAudioInput(); g_dl->in->Release(); g_dl->in = nullptr; } }
// Вхід карти вже наш — вмикаємо звук карти (усі канали, які вона дає: рівні видно завжди) і роздавання до запуску потоків.
static void dlShare(IDeckLinkInput* in) {
    static bool done = false; if (done) return; done = true;
    IDeckLinkProfileAttributes* a = nullptr; int64_t most = 2;
    if (in->QueryInterface(IID_IDeckLinkProfileAttributes, (void**)&a) == S_OK) { most = attrInt(a, BMDDeckLinkMaximumAudioChannels, 2); a->Release(); }
    for (int n : {16, 8, 2}) if (n <= std::max<int64_t>(2, most) && in->EnableAudioInput(bmdAudioSampleRate48kHz, bmdAudioSampleType32bitInteger, n) == S_OK) { g_audioCh = n; break; }
    g_share.start();
}

[[noreturn]] static void fail(const std::string& code, const std::string& detail = "") {
    g_share.stop();
    out.status("error", code, detail); out.flushStatuses(); _exit(2);
}

static void runDeckLink(const std::string& key, int64_t conn, const std::string& modeArg) {
    DLDev* dev = nullptr; static std::vector<DLDev> all = deckLinks();
    for (auto& d : all) if (d.key == key) dev = &d;
    if (!dev) fail("gone");
    if (dev->busy) fail("busy");                       // захоплена іншою програмою — не чіпаємо ні вхід, ні режим
    static IDeckLinkConfiguration* cfg = nullptr;       // тримаємо до виходу: тимчасова зміна входу діє, поки живий об’єкт
    if (dev->dl->QueryInterface(IID_IDeckLinkConfiguration, (void**)&cfg) == S_OK && conn) {
        int64_t cur = 0; cfg->GetInt(bmdDeckLinkConfigVideoInputConnection, &cur);
        if (cur != conn && cfg->SetInt(bmdDeckLinkConfigVideoInputConnection, conn) != S_OK) fail("input");
    }
    IDeckLinkInput* in = nullptr; if (dev->dl->QueryInterface(IID_IDeckLinkInput, (void**)&in) != S_OK) fail("nocapture");
    std::vector<Mode> modes = modesOf(in);
    g_dl = new DLCapture(); g_dl->in = in;
    bool autoMode = modeArg.empty() || modeArg == "auto";
    g_dl->detect = autoMode && dev->detect;
    BMDDisplayMode want = bmdModeHD1080p25;
    if (!autoMode) want = (BMDDisplayMode)strtoul(modeArg.c_str(), nullptr, 10);
    for (auto& m : modes) if (m.id == want) g_dl->use(m);
    in->SetCallback(g_dl);
#ifdef __x86_64__
    static DLMemory memory; if (!getenv("BMPCC_DL_MEM")) in->SetVideoInputFrameMemoryAllocator(&memory);      // BMPCC_DL_MEM=1 — пам’ять драйвера (для порівняння)
#endif
    auto enable = [in](const Mode& m, BMDVideoInputFlags fl) {
        in->StopStreams(); in->DisableVideoInput();
        g_dl->use(m);
        if (in->EnableVideoInput(m.id, bmdFormat8BitYUV, fl) != S_OK) return false;
        dlShare(in);
        return in->StartStreams() == S_OK;
    };
    if (!autoMode || dev->detect) {
        g_dl->curMode = want;
        HRESULT r = in->EnableVideoInput(want, bmdFormat8BitYUV, g_dl->detect ? bmdVideoInputEnableFormatDetection : bmdVideoInputFlagDefault);
        if (r == E_ACCESSDENIED) fail("busy");
        if (r != S_OK) fail("mode");
        dlShare(in);
        if (in->StartStreams() != S_OK) fail("start");
    } else {
        // карта без автовизначення формату: перебираємо поширені режими, доки не з’явиться сигнал
        static const BMDDisplayMode order[] = {bmdModeHD1080p25, bmdModeHD1080p30, bmdModeHD1080p50, bmdModeHD1080p6000, bmdModeHD1080p24,
            bmdModeHD1080p2398, bmdModeHD1080p2997, bmdModeHD1080p5994, bmdModeHD1080i50, bmdModeHD1080i5994, bmdModeHD1080i6000, bmdModeHD720p50, bmdModeHD720p60, bmdModeHD720p5994};
        std::vector<Mode> scan; for (auto o : order) for (auto& m : modes) if (m.id == o) scan.push_back(m);
        if (scan.empty()) scan = modes;
        if (scan.empty()) fail("mode");
        std::thread([scan, enable]() mutable {
            size_t i = 0; bool first = true;
            while (true) {
                if (!enable(scan[i], bmdVideoInputFlagDefault)) { if (first) fail("busy"); }
                first = false;
                long long t0 = nowMs();
                while (nowMs() - t0 < 700 && g_dl->signalMs < t0) std::this_thread::sleep_for(std::chrono::milliseconds(50));
                if (g_dl->signalMs >= t0) { while (nowMs() - g_dl->signalMs < 2000) std::this_thread::sleep_for(std::chrono::milliseconds(200)); }
                else if (i == scan.size() - 1) g_dl->announce("nosignal");
                i = (i + 1) % scan.size();
            }
        }).detach();
    }
}

// ---------------------------------------------------------------------------------------------------------- AVFoundation
static NSArray<AVCaptureDevice*>* cameras() {
    NSMutableArray* types = [NSMutableArray arrayWithObject:AVCaptureDeviceTypeBuiltInWideAngleCamera];
    if (@available(macOS 14.0, *)) { [types addObject:AVCaptureDeviceTypeExternal]; [types addObject:AVCaptureDeviceTypeContinuityCamera]; }
    else {
#pragma clang diagnostic push
#pragma clang diagnostic ignored "-Wdeprecated-declarations"
        [types addObject:AVCaptureDeviceTypeExternalUnknown];
#pragma clang diagnostic pop
    }
    return [AVCaptureDeviceDiscoverySession discoverySessionWithDeviceTypes:types mediaType:AVMediaTypeVideo position:AVCaptureDevicePositionUnspecified].devices;
}
static double maxFps(AVCaptureDeviceFormat* f) { double r = 0; for (AVFrameRateRange* g in f.videoSupportedFrameRateRanges) r = MAX(r, g.maxFrameRate); return r; }
static std::string avModeId(int w, int h, double fps) { return std::to_string(w) + "x" + std::to_string(h) + "@" + std::to_string((int)(fps + 0.5)); }

@interface Frames : NSObject <AVCaptureVideoDataOutputSampleBufferDelegate>
@property double fps;
@property std::string mode;
@end
@implementation Frames { bool _running; }
- (void)captureOutput:(AVCaptureOutput*)o didOutputSampleBuffer:(CMSampleBufferRef)sb fromConnection:(AVCaptureConnection*)c {
    CVImageBufferRef pb = CMSampleBufferGetImageBuffer(sb); if (!pb) return;
    long long last = g_lastFrameMs;
    if (!_running || nowMs() - last > 1500) { _running = true; out.status("running", "", _mode); }
    CVPixelBufferLockBaseAddress(pb, kCVPixelBufferLock_ReadOnly);
    int n, d; rational(_fps > 0 ? _fps : 25, n, d);
    g_pipe.push(CVPixelBufferGetBaseAddress(pb), (int)CVPixelBufferGetWidth(pb), (int)CVPixelBufferGetHeight(pb), (int)CVPixelBufferGetBytesPerRow(pb), n, d, _fps, Pipeline::BGRA, false);
    CVPixelBufferUnlockBaseAddress(pb, kCVPixelBufferLock_ReadOnly);
}
@end

static void runCamera(const std::string& uid, const std::string& modeArg) {
    AVAuthorizationStatus s = [AVCaptureDevice authorizationStatusForMediaType:AVMediaTypeVideo];
    if (s == AVAuthorizationStatusNotDetermined) {
        out.status("permission");
        dispatch_semaphore_t sem = dispatch_semaphore_create(0);
        [AVCaptureDevice requestAccessForMediaType:AVMediaTypeVideo completionHandler:^(BOOL) { dispatch_semaphore_signal(sem); }];
        dispatch_semaphore_wait(sem, DISPATCH_TIME_FOREVER);
        s = [AVCaptureDevice authorizationStatusForMediaType:AVMediaTypeVideo];
    }
    if (s != AVAuthorizationStatusAuthorized) fail("denied");
    AVCaptureDevice* dev = nil; NSString* want = [NSString stringWithUTF8String:uid.c_str()];
    for (AVCaptureDevice* d in cameras()) if ([d.uniqueID isEqualToString:want]) dev = d;
    if (!dev) fail("gone");
    // формат, який пристрій тримає зараз, — запам’ятовуємо ДО створення сесії: інакше пресет сесії міг би його замінити
    AVCaptureDeviceFormat* before = dev.activeFormat;
    bool shared = dev.inUseByAnotherApplication;          // камеру тримає ще одна програма — формат їй не чіпаємо
    NSError* err = nil;
    AVCaptureDeviceInput* input = [AVCaptureDeviceInput deviceInputWithDevice:dev error:&err];
    if (!input) fail("busy", err.localizedDescription.UTF8String ?: "");
    static AVCaptureSession* session; session = [AVCaptureSession new];
    if (![session canAddInput:input]) fail("busy");
    [session addInput:input];
    static AVCaptureVideoDataOutput* output; output = [AVCaptureVideoDataOutput new];
    output.videoSettings = @{(id)kCVPixelBufferPixelFormatTypeKey: @(kCVPixelFormatType_32BGRA)};
    output.alwaysDiscardsLateVideoFrames = YES;
    static Frames* frames; frames = [Frames new];
    [output setSampleBufferDelegate:frames queue:dispatch_queue_create("frames", DISPATCH_QUEUE_SERIAL)];
    if (![session canAddOutput:output]) fail("start");
    [session addOutput:output];
    // формат: вибраний користувачем; інакше (або коли камера спільна) — той, що пристрій тримав
    AVCaptureDeviceFormat* pick = nil; double pickFps = 0;
    if (!shared) for (AVCaptureDeviceFormat* f in dev.formats) {
        CMVideoDimensions d = CMVideoFormatDescriptionGetDimensions(f.formatDescription);
        if (avModeId(d.width, d.height, maxFps(f)) == modeArg) { pick = f; pickFps = maxFps(f); break; }
    }
    if (!pick) pick = before;
    bool locked = false;
    if (pick && [dev lockForConfiguration:&err]) {
        dev.activeFormat = pick; locked = true;          // замок тримаємо під час запуску — так macOS не міняє формат
    }
    AVCaptureDeviceFormat* active = dev.activeFormat;
    CMVideoDimensions d = CMVideoFormatDescriptionGetDimensions(active.formatDescription);
    frames.fps = pickFps > 0 ? pickFps : maxFps(active);
    frames.mode = std::to_string(d.width) + "×" + std::to_string(d.height);
    [[NSNotificationCenter defaultCenter] addObserverForName:AVCaptureSessionRuntimeErrorNotification object:session queue:nil usingBlock:^(NSNotification* n) {
        NSError* e = n.userInfo[AVCaptureSessionErrorKey]; fail("start", e.localizedDescription.UTF8String ?: ""); }];
    [[NSNotificationCenter defaultCenter] addObserverForName:AVCaptureDeviceWasDisconnectedNotification object:dev queue:nil usingBlock:^(NSNotification*) { fail("gone"); }];
    [session startRunning];
    if (locked) [dev unlockForConfiguration];
    g_share.start();
    std::thread([] {                                          // кадрів немає понад 2 с — «немає сигналу»
        bool silent = false; long long t0 = nowMs();
        while (true) {
            std::this_thread::sleep_for(std::chrono::milliseconds(500));
            long long last = g_lastFrameMs;
            bool now = nowMs() - std::max(last, t0) > 2500;
            if (now && !silent) out.status("nosignal");
            silent = now;
        }
    }).detach();
}

// ------------------------------------------------------------------------------------------------------- NDI: прийом
// Пошук у мережі: чекаємо до maxMs, а коли джерела вже є й нових немає 800 мс — досить.
static void listNDI(int maxMs) {
    std::vector<std::string> names;
    const NDIlib_v6* L = ndiLib();
    if (L) {
        NDIlib_find_create_t fc; fc.show_local_sources = true;
        if (NDIlib_find_instance_t f = L->find_create_v2(&fc)) {
            long long t0 = nowMs(), changed = 0; uint32_t n = 0;
            while (nowMs() - t0 < maxMs) {
                if (L->find_wait_for_sources(f, 200)) changed = nowMs();
                L->find_get_current_sources(f, &n);
                if (n > 0 && changed && nowMs() - changed > 800) break;
            }
            const NDIlib_source_t* src = L->find_get_current_sources(f, &n);
            for (uint32_t i = 0; i < n; i++) if (src[i].p_ndi_name) names.push_back(src[i].p_ndi_name);
            L->find_destroy(f);
        }
    }
    std::sort(names.begin(), names.end());
    std::string j = "{\"ndi\":"; j += L ? "true" : "false"; j += ",\"devices\":[";
    for (size_t i = 0; i < names.size(); i++) {
        if (i) j += ",";
        j += "{\"id\":\"ndi:" + esc(names[i]) + "\",\"kind\":\"ndi\",\"name\":\"" + esc(names[i]) + "\",\"port\":\"NDI\",\"busy\":false,"
             "\"modes\":[{\"id\":\"low\",\"label\":\"NDI proxy\",\"w\":0,\"h\":0,\"fps\":0}]}";
    }
    j += "]}\n";
    write(g_outFd, j.data(), j.size());
}

static void runNDI(const std::string& name, const std::string& modeArg) {
    const NDIlib_v6* L = ndiLib(); if (!L) fail("ndilib");
    static std::string source; source = name;
    NDIlib_recv_create_v3_t rc;
    rc.source_to_connect_to.p_ndi_name = source.c_str();             // приймач сам знайде джерело за назвою й перепідключиться
    rc.color_format = NDIlib_recv_color_format_UYVY_BGRA;            // UYVY — рідний формат NDI, без зайвих перетворень
    rc.bandwidth = modeArg == "low" ? NDIlib_recv_bandwidth_lowest : NDIlib_recv_bandwidth_highest;
    rc.allow_video_fields = false;                                       // черезрядкове — одразу в прогресивне
    rc.p_ndi_recv_name = "BMPCC Control";
    NDIlib_recv_instance_t recv = L->recv_create_v3(&rc);
    if (!recv) fail("start");
    std::thread([L, recv] {
        long long t0 = nowMs(), lastVideo = 0; bool silent = false; std::string mode;
        while (true) {
            NDIlib_video_frame_v2_t v; NDIlib_audio_frame_v3_t au;
            const NDIlib_frame_type_e got = L->recv_capture_v3(recv, &v, &au, nullptr, 500);
            if (got == NDIlib_frame_type_audio) {
                if (au.p_data && au.FourCC == NDIlib_FourCC_audio_type_FLTP && g_audio.embedded()) g_audio.floats((const float*)au.p_data, au.no_samples, au.no_channels, au.sample_rate, (size_t)au.channel_stride_in_bytes);
                L->recv_free_audio_v3(recv, &au);
            }
            if (got == NDIlib_frame_type_video) {
                lastVideo = nowMs();
                double fps = v.frame_rate_D > 0 ? (double)v.frame_rate_N / v.frame_rate_D : 0;
                std::string m = std::to_string(v.xres) + "×" + std::to_string(v.yres) + " · NDI";
                if (silent || m != mode) { mode = m; silent = false; out.status("running", "", mode); }
                const bool yuv = v.FourCC == NDIlib_FourCC_video_type_UYVY || v.FourCC == NDIlib_FourCC_video_type_UYVA;      // UYVA: прозорість — окремо після кадру
                if (v.p_data && (yuv || v.FourCC == NDIlib_FourCC_video_type_BGRA || v.FourCC == NDIlib_FourCC_video_type_BGRX))
                    g_pipe.push(v.p_data, v.xres, v.yres, v.line_stride_in_bytes, v.frame_rate_N, v.frame_rate_D, fps, yuv ? Pipeline::UYVY : Pipeline::BGRA, false);
                L->recv_free_video_v2(recv, &v);
            }
            if (!silent && nowMs() - std::max(lastVideo, t0) > 3000) { silent = true; out.status("nosignal"); }
        }
    }).detach();
}

// ---------------------------------------------------------------------------------------------------------- тестова таблиця
static void runTest() {
    std::thread([] {
        auto env = [](const char* k, int d) { const char* v = getenv(k); int n = v ? atoi(v) : 0; return n > 0 ? n : d; };
        const int W = env("BMPCC_TEST_W", 1280) & ~1, H = env("BMPCC_TEST_H", 720) & ~1, FPS = env("BMPCC_TEST_FPS", 25);
        std::vector<uint8_t> px((size_t)W * H * 4), nz;
        const bool tone = env("BMPCC_TEST_TONE", 0) > 0; long long ph = 0;
        const int noise = env("BMPCC_TEST_NOISE", 0); uint32_t rs = 2463534242u;      // σ шуму на кожному кадрі: для перевірки шумодава NDI; 0 — без шуму
        const uint32_t bars[7] = {0xFFC0C0C0, 0xFFC0C000, 0xFF00C0C0, 0xFF00C000, 0xFFC000C0, 0xFFC00000, 0xFF0000C0};   // 0xAARRGGBB
        out.status("running", "", "test " + std::to_string(W) + "×" + std::to_string(H));
        g_share.start();
        auto next = std::chrono::steady_clock::now();
        for (long n = 0;; n++) {
            for (int y = 0; y < H; y++) {
                uint32_t* r = (uint32_t*)(px.data() + (size_t)y * W * 4);
                for (int x = 0; x < W; x++) {
                    uint32_t c = y < H * 3 / 4 ? bars[x * 7 / W] : (uint32_t)(0xFF000000 | (x * 255 / W) * 0x010101);
                    if (abs(x - (int)(n * 8 % W)) < 6) c = 0xFFFFFFFF;
                    if ((x == W / 2 || y == H / 2) && abs(x - W / 2) < 120 && abs(y - H / 2) < 120) c = 0xFF000000;
                    r[x] = c;
                }
            }
            const uint8_t* src = px.data();
            if (noise > 0) {
                nz = px;
                for (size_t i = 0; i < nz.size(); i++) if ((i & 3) != 3) {
                    rs ^= rs << 13; rs ^= rs >> 17; rs ^= rs << 5;                  // xorshift32; сума 4 байтів ≈ нормальний розподіл (σ ≈ 148)
                    const int s = (int)((rs & 0xFF) + ((rs >> 8) & 0xFF) + ((rs >> 16) & 0xFF) + ((rs >> 24) & 0xFF)) - 510;
                    nz[i] = (uint8_t)std::min(255, std::max(0, (int)nz[i] + s * noise / 148));
                }
                src = nz.data();
            }
            g_pipe.push(src, W, H, W * 4, FPS, 1, FPS, Pipeline::BGRA, false);
            if (tone && g_audio.embedded()) {                               // тестовий звук: 1 кГц, канал 1 — −20 дБ, канал 2 — −30 дБ
                const int k = 48000 / FPS; std::vector<float> a((size_t)k * 2);
                for (int i = 0; i < k; i++, ph++) { const float q = (float)std::sin(ph * 2 * M_PI * 1000 / 48000); a[i] = q * 0.1f; a[(size_t)k + i] = q * 0.0316f; }
                g_audio.floats(a.data(), k, 2, 48000, (size_t)k * 4);
            }
            next += std::chrono::microseconds(1000000 / FPS);                  // ровно FPS кадрів на секунду, а не «40 мс після роботи»
            std::this_thread::sleep_until(next);
        }
    }).detach();
}

// ---------------------------------------------------------------------------------------------------------- заставка для пульта
// Коли сплиттера немає, а пульт треба підключити через NDI, джерело NDI роздає маленьку заставку: пульт бачить «камеру»
// (PTZ-можливості), керує нею, а картинкою в його вікні перегляду — ця заставка. Два кадри на секунду, кружок блимає.
static void slateText(CGContextRef cx, const char* utf8, double size, double centerX, double y, double r, double g, double b) {
    CTFontRef font = CTFontCreateWithName(CFSTR("Helvetica Neue"), size, nullptr);
    CGColorRef col = CGColorCreateGenericRGB(r, g, b, 1);
    CFStringRef s = CFStringCreateWithCString(nullptr, utf8, kCFStringEncodingUTF8);
    const void* keys[] = {kCTFontAttributeName, kCTForegroundColorAttributeName};
    const void* vals[] = {font, col};
    CFDictionaryRef at = CFDictionaryCreate(nullptr, keys, vals, 2, &kCFTypeDictionaryKeyCallBacks, &kCFTypeDictionaryValueCallBacks);
    CFAttributedStringRef as = CFAttributedStringCreate(nullptr, s, at);
    CTLineRef line = CTLineCreateWithAttributedString(as);
    const double w = CTLineGetTypographicBounds(line, nullptr, nullptr, nullptr);
    CGContextSetTextPosition(cx, centerX - w / 2, y);
    CTLineDraw(line, cx);
    CFRelease(line); CFRelease(as); CFRelease(at); CFRelease(s); CGColorRelease(col); CFRelease(font);
}
static void runSlate() {
    std::thread([] {
        const int W = 640, H = 360;
        std::vector<uint8_t> px((size_t)W * H * 4);
        CGColorSpaceRef cs = CGColorSpaceCreateDeviceRGB();
        out.status("running", "", "PTZ");
        g_share.start();
        auto next = std::chrono::steady_clock::now();
        for (long n = 0;; n++) {
            if (CGContextRef cx = CGBitmapContextCreate(px.data(), W, H, 8, W * 4, cs, kCGImageAlphaNoneSkipFirst | kCGBitmapByteOrder32Little)) {
                CGContextSetRGBFillColor(cx, 0.055, 0.075, 0.11, 1); CGContextFillRect(cx, CGRectMake(0, 0, W, H));
                CGContextSetRGBStrokeColor(cx, 0.20, 0.55, 0.95, 1); CGContextSetLineWidth(cx, 4); CGContextStrokeRect(cx, CGRectMake(12, 12, W - 24, H - 24));
                slateText(cx, "BMPCC Control", 46, W / 2.0, H * 0.56, 0.95, 0.95, 0.97);
                slateText(cx, g_share.active() ? "NDI PTZ" : "PTZ", 30, W / 2.0, H * 0.42, 0.40, 0.75, 1.0);
                slateText(cx, "відео вимкнене — оберіть пристрій на «Зйомці»", 20, W / 2.0, H * 0.28, 0.65, 0.70, 0.78);
                CGContextSetRGBFillColor(cx, n % 2 ? 0.2 : 0.1, n % 2 ? 0.9 : 0.4, n % 2 ? 0.4 : 0.2, 1);
                CGContextFillEllipseInRect(cx, CGRectMake(W - 52, H - 52, 20, 20));
                CGContextRelease(cx);
            }
            g_pipe.push(px.data(), W, H, W * 4, 2, 1, 2, Pipeline::BGRA, false);
            next += std::chrono::milliseconds(g_rtsp.viewers() > 0 ? 100 : 500);     // декодеру пульта потрібен рівний потік
            std::this_thread::sleep_until(next);
        }
    }).detach();
}

// ---------------------------------------------------------------------------------------------------------- команди
static void list(bool test) {
    std::string j = "{\"devices\":["; bool first = true;
    auto sep = [&] { if (!first) j += ","; first = false; };
    for (auto& d : deckLinks()) {
        IDeckLinkInput* in = nullptr; std::vector<Mode> modes;
        if (d.dl->QueryInterface(IID_IDeckLinkInput, (void**)&in) == S_OK) { modes = modesOf(in); in->Release(); }
        std::string mj;
        for (auto& m : modes) { if (!mj.empty()) mj += ","; mj += "{\"id\":\"" + std::to_string((uint32_t)m.id) + "\",\"label\":\"" + esc(m.label) + "\",\"w\":" + std::to_string(m.w) + ",\"h\":" + std::to_string(m.h) + ",\"fps\":" + num(m.fps) + "}"; }
        for (auto& c : CONNS) if (d.conns & c.bit) {
            sep();
            j += "{\"id\":\"dl:" + d.key + ":" + std::to_string(c.bit) + "\",\"kind\":\"decklink\",\"name\":\"" + esc(d.name) + "\",\"port\":\"" + c.name +
                 "\",\"busy\":" + (d.busy ? "true" : "false") + ",\"playing\":" + ((d.busyBits & bmdDevicePlaybackBusy) ? "true" : "false") + ",\"duplex\":\"" + (d.duplex == bmdDuplexHalf ? "half" : d.duplex == bmdDuplexSimplex ? "simplex" : "full") + "\",\"detect\":" + (d.detect ? "true" : "false") + ",\"modes\":[" + mj + "]}";
        }
    }
    for (AVCaptureDevice* d in cameras()) {
        sep();
        j += "{\"id\":\"av:" + esc(d.uniqueID.UTF8String) + "\",\"kind\":\"camera\",\"name\":\"" + esc(d.localizedName.UTF8String) + "\",\"port\":\"\",\"busy\":false,\"shared\":" + (d.inUseByAnotherApplication ? "true" : "false") + ",\"modes\":[";
        std::vector<std::string> seen; bool mf = true;
        for (AVCaptureDeviceFormat* f in d.formats) {
            CMVideoDimensions s = CMVideoFormatDescriptionGetDimensions(f.formatDescription); double fps = maxFps(f);
            std::string id = avModeId(s.width, s.height, fps); if (std::find(seen.begin(), seen.end(), id) != seen.end()) continue; seen.push_back(id);
            if (!mf) j += ","; mf = false;
            j += "{\"id\":\"" + id + "\",\"label\":\"" + std::to_string(s.width) + "×" + std::to_string(s.height) + " · " + std::to_string((int)(fps + 0.5)) + "\",\"w\":" + std::to_string(s.width) + ",\"h\":" + std::to_string(s.height) + ",\"fps\":" + num(fps) + "}";
        }
        j += "]}";
    }
    if (test) { sep(); j += "{\"id\":\"test:bars\",\"kind\":\"test\",\"name\":\"Test pattern\",\"port\":\"\",\"busy\":false,\"modes\":[]}"; }
    j += "],\"audio\":["; first = true;                              // звукові входи Mac (USB-карта захоплення, мікшер, мікрофон)
    for (AVCaptureDevice* d in microphones()) { sep(); j += "{\"id\":\"dev:" + esc(d.uniqueID.UTF8String) + "\",\"name\":\"" + esc(d.localizedName.UTF8String) + "\"}"; }
    j += "]}\n";
    write(g_outFd, j.data(), j.size());
}

[[noreturn]] static void stopAll() { dlStop(); g_share.stop(); _exit(0); }
static void command(const std::string& line) {
    if (line == "preview 0") g_preview = false;
    else if (line == "preview 1") g_preview = true;
    else if (line.rfind("width ", 0) == 0) g_maxW = std::max(160, atoi(line.c_str() + 6));
    else if (line.rfind("denoise ", 0) == 0) g_nr = std::min(3, std::max(0, atoi(line.c_str() + 8)));
    else if (line.rfind("vib ", 0) == 0) g_vib = std::min(100, std::max(-100, atoi(line.c_str() + 4)));
    else if (line == "raw 0") g_raw = false;
    else if (line == "raw 1") g_raw = true;
    else if (line == "luma 0") g_pipe.lumaRegion(0, 0, 0, 0);
    else if (line.rfind("eye ", 0) == 0) g_eye = std::min(15, std::max(0, atoi(line.c_str() + 4)));
    else if (line.rfind("luma ", 0) == 0) { float r[4]; if (sscanf(line.c_str() + 5, "%f %f %f %f", r, r + 1, r + 2, r + 3) == 4) g_pipe.lumaRegion(r[0], r[1], r[2], r[3]); }
    else if (line.rfind("audio ", 0) == 0) audioSource(line.substr(6));
    else if (line.rfind("pair ", 0) == 0) g_audio.channels(atoi(line.c_str() + 5));
    else if (line == "listen 0") g_audio.monitor.set(false);
    else if (line == "listen 1") g_audio.monitor.set(true);
    else if (line.rfind("volume ", 0) == 0) g_audio.monitor.volume(atoi(line.c_str() + 7));
    else if (line == "ptz 0") g_share.setPtz(false);
    else if (line == "ptz 1") g_share.setPtz(true);
    else if (line.rfind("rtsp ", 0) == 0) setRtsp(atoi(line.c_str() + 5));
}

int main(int argc, char** argv) {
    @autoreleasepool {
        std::vector<std::string> a(argv + 1, argv + argc);
        g_outFd = dup(STDOUT_FILENO); dup2(STDERR_FILENO, STDOUT_FILENO);
        auto opt = [&](const char* k) -> std::string { for (size_t i = 0; i + 1 < a.size(); i++) if (a[i] == k) return a[i + 1]; return ""; };
        if (!a.empty() && a[0] == "list") { list(std::find(a.begin(), a.end(), "--test") != a.end()); return 0; }
        if (!a.empty() && a[0] == "list-ndi") { listNDI(3000); _exit(0); }
        if (!a.empty() && a[0] == "faces") { signal(SIGPIPE, SIG_IGN); _exit(faces::run(g_outFd)); }
        if (a.empty() || a[0] != "run") { fprintf(stderr, "bmpcc-capture list [--test] | list-ndi | faces | run --device <id> [--mode <id>] [--maxw N] [--share name] [--ptz] [--rtsp port]\n"); return 1; }
        std::string id = opt("--device"), mode = opt("--mode"), maxw = opt("--maxw"), rtsp = opt("--rtsp");
        if (!maxw.empty()) g_maxW = std::max(160, atoi(maxw.c_str()));
        g_share.want(opt("--share"));
        if (std::find(a.begin(), a.end(), "--ptz") != a.end()) g_ptz = true;
        signal(SIGPIPE, SIG_IGN);
        std::thread([] { out.run(); }).detach();
        // рядки зі stdin — команди; програма закрила stdin або надіслала SIGTERM — відпускаємо пристрій і виходимо
        std::thread([] {
            std::string line; char b[256]; ssize_t n;
            while ((n = read(STDIN_FILENO, b, sizeof b)) > 0)
                for (ssize_t i = 0; i < n; i++) { if (b[i] == '\n') { command(line); line.clear(); } else if (line.size() < 256) line += b[i]; }
            stopAll();
        }).detach();
        signal(SIGTERM, SIG_IGN);
        dispatch_source_t term = dispatch_source_create(DISPATCH_SOURCE_TYPE_SIGNAL, SIGTERM, 0, dispatch_get_global_queue(0, 0));
        dispatch_source_set_event_handler(term, ^{ stopAll(); });
        dispatch_resume(term);
        out.status("starting");
        g_audio.onLevels = [](const std::string& j) { out.often('A', j); };
        g_audio.onAir = [](const float* p, int n, int ch, int rate) { g_share.audio(p, n, ch, rate); };
        g_chain.init();                                        // шейдери — до першого кадру; немає Metal — обробляє процесор
        if (!rtsp.empty()) setRtsp(atoi(rtsp.c_str()));
        if (id.rfind("dl:", 0) == 0) {
            size_t c = id.rfind(':');
            runDeckLink(id.substr(3, c - 3), strtoll(id.c_str() + c + 1, nullptr, 10), mode);
        } else if (id.rfind("av:", 0) == 0) runCamera(id.substr(3), mode);
        else if (id.rfind("ndi:", 0) == 0) runNDI(id.substr(4), mode);
        else if (id == "test:bars") runTest();
        else if (id == "ptz:slate") runSlate();
        else fail("gone");
        dispatch_main();
    }
    return 0;
}
