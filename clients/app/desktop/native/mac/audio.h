// audio.h — звук захоплення (23.12.2026: «немає звуку з камери», «пік-метр у реальному часі»).
//
// Звідки береться: вбудований у сигнал (карта DeckLink — усі канали SDI/HDMI; джерело NDI — його звук) або окремий звуковий вхід
// цього Mac (USB-карта захоплення «USB Digital Audio», мікшер, мікрофон) — вибирає користувач (команда «audio …»).
// Куди йде: рівні по каналах у програму (повідомлення 'A', ~20 разів на секунду — пік-метр), вибрана пара каналів — у роздавання
// NDI і, якщо ввімкнули, у навушники/динаміки цього Mac («listen 1», гучність «volume N»). За замовчуванням прослуховування
// вимкнене: у залі звук із динаміків Mac міг би піти в мікрофони.
// Цифровий нуль (жодного відліку, відмінного від 0) позначаємо окремо: це не «тихо», а «звуку в сигналі немає».
#pragma once
#import <AVFoundation/AVFoundation.h>
#import <AudioToolbox/AudioToolbox.h>
#include <atomic>
#include <cmath>
#include <functional>
#include <mutex>
#include <string>
#include <vector>

/** Прослуховування на цьому Mac: стерео через AudioQueue, запас ~0,12 с. */
class Monitor {
    std::mutex m, ctl; AudioQueueRef q = nullptr; std::vector<float> ring; size_t rd = 0, fill = 0; int rate = 0; bool primed = false; float vol = 0.7f; std::atomic<bool> on{false};
    static void cb(void* u, AudioQueueRef aq, AudioQueueBufferRef b) { ((Monitor*)u)->take(b); AudioQueueEnqueueBuffer(aq, b, 0, nullptr); }
    void take(AudioQueueBufferRef b) {
        float* d = (float*)b->mAudioData; const size_t n = b->mAudioDataBytesCapacity / 8; b->mAudioDataByteSize = b->mAudioDataBytesCapacity;
        std::lock_guard<std::mutex> g(m); const size_t cap = ring.size() / 2, want = (size_t)(rate * 0.12); size_t i = 0;
        if (!primed && fill >= want) primed = true;
        if (primed) for (; i < n && fill > 0; i++, fill--) { d[2 * i] = ring[2 * rd]; d[2 * i + 1] = ring[2 * rd + 1]; rd = (rd + 1) % cap; }
        if (i < n) { primed = false; memset(d + 2 * i, 0, (n - i) * 8); }
    }
    void close() { if (q) { AudioQueueStop(q, true); AudioQueueDispose(q, true); q = nullptr; } }
    bool open(int r) {
        { std::lock_guard<std::mutex> g(m); rate = r; ring.assign((size_t)r * 2, 0); rd = fill = 0; primed = false; }
        AudioStreamBasicDescription f{}; f.mSampleRate = r; f.mFormatID = kAudioFormatLinearPCM; f.mFormatFlags = kAudioFormatFlagIsFloat | kAudioFormatFlagIsPacked;
        f.mBytesPerPacket = f.mBytesPerFrame = 8; f.mFramesPerPacket = 1; f.mChannelsPerFrame = 2; f.mBitsPerChannel = 32;
        if (AudioQueueNewOutput(&f, cb, this, nullptr, nullptr, 0, &q) != noErr) { q = nullptr; return false; }
        AudioQueueSetParameter(q, kAudioQueueParam_Volume, vol);
        for (int i = 0; i < 3; i++) { AudioQueueBufferRef b; if (AudioQueueAllocateBuffer(q, (UInt32)(r / 50) * 8, &b) == noErr) cb(this, q, b); }
        return AudioQueueStart(q, nullptr) == noErr;
    }
public:
    void set(bool v) { on = v; if (!v) { std::lock_guard<std::mutex> g(ctl); close(); } }
    void volume(int v) { std::lock_guard<std::mutex> g(ctl); vol = std::min(100, std::max(0, v)) / 100.0f; vol *= vol; if (q) AudioQueueSetParameter(q, kAudioQueueParam_Volume, vol); }
    void push(const float* st, int n, int r) {
        if (!on || n <= 0) return;
        std::lock_guard<std::mutex> c(ctl);
        if (!on) return;
        if (!q || r != rate) { close(); if (!open(r)) { close(); return; } }
        std::lock_guard<std::mutex> g(m); const size_t cap = ring.size() / 2;
        for (int i = 0; i < n; i++) { if (fill == cap) { rd = (rd + 1) % cap; fill--; } const size_t w = (rd + fill) % cap; ring[2 * w] = st[2 * i]; ring[2 * w + 1] = st[2 * i + 1]; fill++; }
        const size_t much = (size_t)(rate * 0.35), want = (size_t)(rate * 0.12);           // годинники карти й Mac трохи різні — зайве відкидаємо
        if (fill > much) { rd = (rd + (fill - want)) % cap; fill = want; }
    }
};

class AudioBus {
    std::mutex m; std::vector<float> peak; std::vector<double> sq; long long acc = 0; int rate = 0; long long zeroRun = 0; std::string src = "embedded"; int pair = 0;
    std::vector<float> inter, planar;
    static double db(double v) { return v > 1e-6 ? 20 * std::log10(v) : -120; }
    void feed(const std::function<float(int, int)>& at, int n, int ch, int r) {             // at(канал, відлік)
        if (n <= 0 || ch <= 0 || r <= 0) return;
        int p; std::string msg;
        {
            std::lock_guard<std::mutex> g(m);
            if ((int)peak.size() != ch || r != rate) { peak.assign(ch, 0); sq.assign(ch, 0); acc = 0; rate = r; zeroRun = 0; }
            bool any = false;
            for (int c = 0; c < ch; c++) { float pk = peak[c]; double s = sq[c]; for (int i = 0; i < n; i++) { const float v = at(c, i), a = std::fabs(v); if (a > pk) pk = a; s += (double)v * v; } if (s > 0) any = true; peak[c] = pk; sq[c] = s; }
            acc += n; zeroRun = any ? 0 : zeroRun + n; p = pair < ch ? pair : 0;
            if (acc >= r / 20) {
                msg = "{\"src\":\"" + src + "\",\"rate\":" + std::to_string(r) + ",\"pair\":" + std::to_string(p) + ",\"zero\":" + (zeroRun > 2LL * r ? "true" : "false") + ",\"error\":\"\",\"peak\":[";
                char b[24]; for (int c = 0; c < ch; c++) { snprintf(b, sizeof b, "%s%.1f", c ? "," : "", db(peak[c])); msg += b; }
                msg += "],\"rms\":["; for (int c = 0; c < ch; c++) { snprintf(b, sizeof b, "%s%.1f", c ? "," : "", db(std::sqrt(sq[c] / acc))); msg += b; }
                msg += "]}"; std::fill(peak.begin(), peak.end(), 0.f); std::fill(sq.begin(), sq.end(), 0.0); acc = 0;
            }
        }
        if (!msg.empty() && onLevels) onLevels(msg);
        const int p2 = p + 1 < ch ? p + 1 : p;                                               // моно — в обидва вуха
        inter.resize((size_t)n * 2); planar.resize((size_t)n * 2);
        for (int i = 0; i < n; i++) { const float a = at(p, i), b = at(p2, i); inter[2 * i] = a; inter[2 * i + 1] = b; planar[i] = a; planar[(size_t)n + i] = b; }
        monitor.push(inter.data(), n, r);
        if (onAir) onAir(planar.data(), n, 2, r);
    }
public:
    Monitor monitor;
    std::function<void(const std::string&)> onLevels;                                         // JSON для програми
    std::function<void(const float*, int, int, int)> onAir;                                   // канали окремо, відліків, каналів, частота
    std::string source() { std::lock_guard<std::mutex> g(m); return src; }
    void source(const std::string& s) { std::lock_guard<std::mutex> g(m); src = s; peak.clear(); zeroRun = 0; }
    void channels(int first) { std::lock_guard<std::mutex> g(m); pair = std::max(0, first); }
    void error(const std::string& e) { if (onLevels) onLevels("{\"src\":\"" + source() + "\",\"rate\":0,\"pair\":0,\"zero\":false,\"error\":\"" + e + "\",\"peak\":[],\"rms\":[]}"); }
    bool embedded() { std::lock_guard<std::mutex> g(m); return src == "embedded"; }
    void int32(const int32_t* s, int n, int ch, int r) { feed([=](int c, int i) { return (float)(s[(size_t)i * ch + c] / 2147483648.0); }, n, ch, r); }
    void floats(const float* s, int n, int ch, int r, size_t stride) { feed([=](int c, int i) { return ((const float*)((const uint8_t*)s + stride * c))[i]; }, n, ch, r); }
    void interleaved(const float* s, int n, int ch, int r) { feed([=](int c, int i) { return s[(size_t)i * ch + c]; }, n, ch, r); }
};
static AudioBus g_audio;

// ---- окремий звуковий вхід Mac
static std::atomic<long> g_audioInGot{0};                                                     // скільки порцій звуку прийшло з відкритого входу
@interface AudioIn : NSObject <AVCaptureAudioDataOutputSampleBufferDelegate>
@end
@implementation AudioIn
- (void)captureOutput:(AVCaptureOutput*)o didOutputSampleBuffer:(CMSampleBufferRef)sb fromConnection:(AVCaptureConnection*)c {
    const AudioStreamBasicDescription* f = CMAudioFormatDescriptionGetStreamBasicDescription(CMSampleBufferGetFormatDescription(sb));
    CMBlockBufferRef bb = CMSampleBufferGetDataBuffer(sb); if (!f || !bb || !(f->mFormatFlags & kAudioFormatFlagIsFloat) || f->mBitsPerChannel != 32) return;
    size_t total = 0; char* p = nullptr; const int n = (int)CMSampleBufferGetNumSamples(sb), ch = (int)f->mChannelsPerFrame;
    if (CMBlockBufferGetDataPointer(bb, 0, nullptr, &total, &p) != kCMBlockBufferNoErr || !p || total < (size_t)n * ch * 4) return;
    g_audioInGot++;
    g_audio.interleaved((const float*)p, n, ch, (int)f->mSampleRate);
}
@end
static NSArray<AVCaptureDevice*>* microphones() {
    NSMutableArray* t = [NSMutableArray array];
    if (@available(macOS 14.0, *)) { [t addObject:AVCaptureDeviceTypeMicrophone]; [t addObject:AVCaptureDeviceTypeExternal]; }
    else {
#pragma clang diagnostic push
#pragma clang diagnostic ignored "-Wdeprecated-declarations"
        [t addObject:AVCaptureDeviceTypeBuiltInMicrophone]; [t addObject:AVCaptureDeviceTypeExternalUnknown];
#pragma clang diagnostic pop
    }
    return [AVCaptureDeviceDiscoverySession discoverySessionWithDeviceTypes:t mediaType:AVMediaTypeAudio position:AVCaptureDevicePositionUnspecified].devices;
}
/**
 * Перемкнути джерело звуку: «embedded», «none» або «dev:<uid>». Дозвіл на мікрофон macOS питає лише для «dev:».
 * Про кожну невдачу з «dev:» програма дізнається словом у повідомленні 'A' (permission, denied, gone, busy, silent) — мовчати не можна:
 * у 2.2.8 вхід комп’ютера не відкривався взагалі, а у вікні вічно стояло «чекаю на звук» (24.12.2026).
 */
static void audioSource(const std::string& asked, bool afterAsk = false) {
    static dispatch_queue_t work = dispatch_queue_create("audio-source", DISPATCH_QUEUE_SERIAL);
    static AVCaptureSession* session = nil; static AudioIn* sink = nil;
    // Копія, а не посилання. Блок нижче працює вже ПІСЛЯ повернення звідси, а блок Objective-C++ захоплює посилання C++ саме як
    // посилання: рядка викликача (тимчасового — line.substr(6)) на той час уже немає. Саме через це у 2.2.8 «dev:…» мовчки не відкривався.
    const std::string what = asked;
    if (!afterAsk) g_audio.source(what);
    dispatch_async(work, ^{
        if (afterAsk && g_audio.source() != what) return;                       // поки людина відповідала системі, джерело змінили — це вже не наша справа
        if (session) { [session stopRunning]; session = nil; sink = nil; }
        if (what.rfind("dev:", 0) != 0 || g_audio.source() != what) return;
        // Спершу — чи є такий вхід (перелік система віддає без дозволу): про від’єднаний пристрій дозволу не питаємо
        AVCaptureDevice* dev = nil; NSString* uid = [NSString stringWithUTF8String:what.c_str() + 4];
        for (AVCaptureDevice* d in microphones()) if ([d.uniqueID isEqualToString:uid]) dev = d;
        if (!dev) { g_audio.error("gone"); return; }
        AVAuthorizationStatus s = [AVCaptureDevice authorizationStatusForMediaType:AVMediaTypeAudio];
        if (s == AVAuthorizationStatusNotDetermined && !afterAsk) {
            // Чергу не тримаємо: відповіді людини можна чекати довго, а джерело за цей час можуть змінити (тоді embedded має запрацювати одразу)
            g_audio.error("permission");
            [AVCaptureDevice requestAccessForMediaType:AVMediaTypeAudio completionHandler:^(BOOL) { audioSource(what, true); }];
            return;
        }
        if (s != AVAuthorizationStatusAuthorized) { g_audio.error("denied"); return; }
        NSError* e = nil; AVCaptureDeviceInput* in = [AVCaptureDeviceInput deviceInputWithDevice:dev error:&e];
        AVCaptureSession* ss = [AVCaptureSession new]; AVCaptureAudioDataOutput* o = [AVCaptureAudioDataOutput new];
        o.audioSettings = @{AVFormatIDKey: @(kAudioFormatLinearPCM), AVSampleRateKey: @48000, AVLinearPCMBitDepthKey: @32, AVLinearPCMIsFloatKey: @YES, AVLinearPCMIsNonInterleaved: @NO, AVLinearPCMIsBigEndianKey: @NO};
        if (!in || ![ss canAddInput:in] || ![ss canAddOutput:o]) { g_audio.error("busy"); return; }
        sink = [AudioIn new]; [o setSampleBufferDelegate:sink queue:dispatch_queue_create("audio-in", DISPATCH_QUEUE_SERIAL)];
        [ss addInput:in]; [ss addOutput:o]; const long before = g_audioInGot; session = ss; [ss startRunning];
        if (!ss.isRunning) { session = nil; sink = nil; g_audio.error("busy"); return; }
        // Вхід відкрився, але може нічого не віддавати (пристрій завис, драйвер мовчить): через 3 с без жодної порції — кажемо про це
        dispatch_after(dispatch_time(DISPATCH_TIME_NOW, 3 * NSEC_PER_SEC), work, ^{ if (session == ss && g_audioInGot == before) g_audio.error("silent"); });
    });
}
