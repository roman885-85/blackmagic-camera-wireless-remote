// Пошук облич на кадрах від програми (08.12.2026): `bmpcc-capture faces` — ОКРЕМИЙ процес поруч із захопленням, тож
// збій Vision не зачіпає ні відео, ні NDI. Лише знаходить, де в кадрі обличчя; хто це — не визначає й нічого не зберігає.
//   stdin:  "BMF1" | u32 ширина | u32 висота | u32 байтів у рядку | u32 № | f32 x | f32 y | f32 s | пікселі BGRA   (little-endian)
//           x, y, s — обличчя, за яким стежать (центр у частках кадру, висота в частках висоти); s = 0 — ні за ким.
//   stdout: рядок JSON на кожен кадр: {"n":№,"faces":[[x,y,w,h,впевненість],…]} — частки кадру, початок зверху зліва.
//           На старті — {"ready":true}: перший виклик Vision триває секунди, тому прогріваємо наперед.
// stdin закрито (програма вийшла чи вимкнула режим) — виходимо.
//
// Vision по всьому кадру бачить лише обличчя від ~6 % його висоти (виміряно 08.12.2026). Людину здалеку (3–5 %) знаходимо,
// шукаючи ще й по квадратних частинах кадру (0,6 висоти, внахлест): коли ні за ким не стежать — по дві частини за кадр по
// колу, а знайдене в частині пам’ятаємо, доки до неї не дійдуть знову; коли стежать — по квадрату навколо того обличчя.
// Свого на місці немає (вийшов) — теж по дві частини: до 25.12.2026 тоді дивились лише весь кадр, і людину здалеку, що
// повернулась в іншому місці, не знаходили вже ніколи.
#pragma once
#import <CoreVideo/CoreVideo.h>
#import <Vision/Vision.h>
#include <sys/resource.h>
#include <unistd.h>
#include <algorithm>
#include <cmath>
#include <string>
#include <vector>

namespace faces {

static bool readAll(void* to, size_t n) {
    uint8_t* p = (uint8_t*)to;
    while (n) {
        ssize_t r = read(STDIN_FILENO, p, n);
        if (r <= 0) { if (r < 0 && errno == EINTR) continue; return false; }
        p += r; n -= (size_t)r;
    }
    return true;
}

static bool writeAll(int fd, const std::string& s) {
    const char* p = s.data(); size_t n = s.size();
    while (n) {
        ssize_t w = write(fd, p, n);
        if (w <= 0) { if (w < 0 && errno == EINTR) continue; return false; }
        p += w; n -= (size_t)w;
    }
    return true;
}

struct Face { double x, y, w, h, c; };          // частки кадру, початок — зверху зліва
struct Part { double x, y, w, h; };             // частина кадру в тих самих частках

/**
 * Обличчя в частині кадру. Частину не копіюємо: той самий буфер із зсувом на її кут (regionOfInterest не використовуємо —
 * в якій системі координат Vision тоді віддає рамки, залежить від версії macOS). Після кадру в буфері є ще рядок запасу.
 * Мережа працює на відеокарті й бере приблизно 512 точок; підганяє розмір Vision на процесорі, і з великою кольоровою картинкою це
 * дорого: 30–45 мс на пошук проти 16 із чорно-білою. Дрібну (до 512) навпаки — дешевше кольоровою: 19 проти 31. Обличчя
 * знаходяться ті самі (26 справжніх кадрів залу: 110 із 111, упевненість 0,80 і 0,81 — виміряно 23.12.2026).
 */
static bool detect(uint8_t* px, size_t w, size_t h, size_t rowBytes, const Part& p, std::vector<Face>& found) {
    const size_t x0 = std::min(w - 32, (size_t)std::lround(p.x * w)), y0 = std::min(h - 32, (size_t)std::lround(p.y * h));
    const size_t cw = std::max((size_t)32, std::min(w - x0, (size_t)std::lround(p.w * w))), ch = std::max((size_t)32, std::min(h - y0, (size_t)std::lround(p.h * h)));
    static std::vector<uint8_t> gray;
    const bool big = std::min(cw, ch) > 512;
    if (big) {
        gray.resize(cw * (ch + 1));
        for (size_t y = 0; y < ch; y++) {
            const uint8_t* q = px + (y0 + y) * rowBytes + x0 * 4; uint8_t* d = &gray[y * cw];
            for (size_t x = 0; x < cw; x++) d[x] = (uint8_t)((54 * q[4 * x + 2] + 183 * q[4 * x + 1] + 19 * q[4 * x] + 128) >> 8);
        }
    }
    CVPixelBufferRef pb = nullptr;
    if (CVPixelBufferCreateWithBytes(kCFAllocatorDefault, cw, ch, big ? kCVPixelFormatType_OneComponent8 : kCVPixelFormatType_32BGRA, big ? gray.data() : px + y0 * rowBytes + x0 * 4,
            big ? cw : rowBytes, nullptr, nullptr, nullptr, &pb) != kCVReturnSuccess || !pb) return false;
    VNDetectFaceRectanglesRequest* req = [VNDetectFaceRectanglesRequest new];
    NSError* e = nil;
    const bool ok = [[[VNImageRequestHandler alloc] initWithCVPixelBuffer:pb options:@{}] performRequests:@[req] error:&e];
    if (ok) for (VNFaceObservation* o in req.results) {
        const CGRect b = o.boundingBox;                                 // у частках частини, початок — знизу зліва
        found.push_back({(x0 + b.origin.x * cw) / w, (y0 + (1.0 - b.origin.y - b.size.height) * ch) / h, b.size.width * cw / w, b.size.height * ch / h, (double)o.confidence});
    }
    CVPixelBufferRelease(pb);
    return ok;
}

/** Квадратні (в пікселях) частини для дрібних облич: сторона 0,6 висоти кадру, сусідні перекриваються на п’яту. */
static std::vector<Part> tiles(size_t w, size_t h) {
    const double side = 0.6, aspect = (double)w / (double)h;
    const double sw = std::min(1.0, side / aspect), sh = side;
    const int cols = std::max(1, (int)std::ceil((aspect - 0.2 * side) / (0.8 * side)));
    const int rows = std::max(1, (int)std::ceil((1.0 - 0.2 * side) / (0.8 * side)));
    std::vector<Part> v;
    for (int r = 0; r < rows; r++) for (int c = 0; c < cols; c++)
        v.push_back({cols > 1 ? (1.0 - sw) * c / (cols - 1) : (1.0 - sw) / 2, rows > 1 ? (1.0 - sh) * r / (rows - 1) : (1.0 - sh) / 2, sw, sh});
    return v;
}

/** Квадрат навколо обличчя, за яким стежать: щонайменше 0,35 висоти кадру, чотири його висоти. */
static Part around(double x, double y, double s, size_t w, size_t h) {
    const double side = std::min(1.0, std::max(0.35, 4.0 * s)), aspect = (double)w / (double)h;
    const double pw = std::min(1.0, side / aspect), ph = side;
    return {std::min(std::max(0.0, x - pw / 2), 1.0 - pw), std::min(std::max(0.0, y - ph / 2), 1.0 - ph), pw, ph};
}

/** Одне й те саме обличчя з різних частин: перетин — більш ніж половина меншої рамки. */
static bool same(const Face& a, const Face& b) {
    const double ix = std::min(a.x + a.w, b.x + b.w) - std::max(a.x, b.x), iy = std::min(a.y + a.h, b.y + b.h) - std::max(a.y, b.y);
    return ix > 0 && iy > 0 && ix * iy > 0.5 * std::min(a.w * a.h, b.w * b.h);
}

constexpr double SMALL = 0.14;                  // більше обличчя видно й по всьому кадру

struct Searcher {
    std::vector<std::vector<Face>> seen;        // знайдене в частинах кадру під час останнього їх огляду
    std::vector<Face> rest;                     // стеження: інші люди — з останнього огляду всього кадру
    size_t next = 0, turn = 0, width = 0, height = 0;

    static void add(std::vector<Face>& to, const std::vector<Face>& v) {
        for (const Face& f : v) { bool dup = false; for (const Face& o : to) dup = dup || same(f, o); if (!dup) to.push_back(f); }
    }

    std::string run(uint8_t* px, size_t w, size_t h, size_t rowBytes, double tx, double ty, double ts, std::string& err) {
        const std::vector<Part> all = tiles(w, h);
        const Part whole{0, 0, 1, 1};
        if (w != width || h != height || ts > 0) { seen.assign(all.size(), {}); }
        if (w != width || h != height || ts <= 0) { rest.clear(); turn = 0; }
        width = w; height = h;
        std::vector<Face> out, v;
        if (ts > 0) {
            // Стежимо: своє обличчя — щоразу (рамку беремо з квадрата навколо нього), увесь кадр заради решти — кожного третього
            // разу або одразу, щойно свого на місці немає. Інші між оглядами стоять, де їх бачили (до третини секунди).
            if (!detect(px, w, h, rowBytes, around(tx, ty, ts, w, h), out)) { err = "vision"; return "[]"; }
            bool own = false;
            for (const Face& f : out) own = own || std::hypot((f.x + f.w / 2 - tx) * w / h, f.y + f.h / 2 - ty) < 0.8 * ts + 0.02;
            if (!own || turn++ % 3 == 0) {
                if (!detect(px, w, h, rowBytes, whole, v)) { err = "vision"; return "[]"; }
                // Знайдене в частинах тут не пам’ятаємо: рамку на нього ставлять одразу, тож місце має бути свіже
                if (!own && ts < SMALL) for (int k = 0; k < 2 && k < (int)all.size(); k++, next++)
                    if (!detect(px, w, h, rowBytes, all[next % all.size()], v)) { err = "vision"; return "[]"; }
                const size_t near = out.size(); add(out, v); rest.assign(out.begin() + near, out.end());
                if (!own) turn = 0;
            } else add(out, rest);
        } else {
            if (!detect(px, w, h, rowBytes, whole, out)) { err = "vision"; return "[]"; }
            for (int k = 0; k < 2 && k < (int)all.size(); k++, next++) {
                std::vector<Face>& part = seen[next % all.size()]; part.clear();
                if (!detect(px, w, h, rowBytes, all[next % all.size()], part)) { err = "vision"; return "[]"; }
            }
            for (const auto& s : seen) add(out, s);
        }
        std::sort(out.begin(), out.end(), [](const Face& a, const Face& b) { return a.h > b.h; });
        std::string j = "[";
        for (const Face& f : out) {
            char one[128];
            snprintf(one, sizeof one, "%s[%.4f,%.4f,%.4f,%.4f,%.2f]", j.size() > 1 ? "," : "", f.x, f.y, f.w, f.h, f.c);
            j += one;
        }
        return j + "]";
    }
};

static std::string search(Searcher& s, uint8_t* px, size_t w, size_t h, size_t rowBytes, double tx, double ty, double ts, std::string& err) {
    @autoreleasepool { return s.run(px, w, h, rowBytes, tx, ty, ts, err); }
}

static int run(int outFd) {
    setpriority(PRIO_PROCESS, 0, 5);                                     // відео й NDI важливіші за пошук облич
    std::vector<uint8_t> px(320 * 241 * 4, 128);
    std::string err;
    Searcher s;
    search(s, px.data(), 320, 240, 320 * 4, 0, 0, 0, err);               // прогрів: Vision завантажує модель
    if (!writeAll(outFd, err.empty() ? "{\"ready\":true}\n" : "{\"ready\":false,\"error\":\"" + err + "\"}\n")) return 0;
    for (;;) {
        char magic[4]; uint32_t head[4]; float t[3];
        if (!readAll(magic, 4) || memcmp(magic, "BMF1", 4) != 0 || !readAll(head, sizeof head) || !readAll(t, sizeof t)) return 0;
        const uint32_t w = head[0], h = head[1], rowBytes = head[2], n = head[3];
        if (w < 32 || h < 32 || w > 4096 || h > 4096 || rowBytes < w * 4 || rowBytes > w * 4 + 256) return 1;
        px.resize((size_t)rowBytes * (h + 1));
        if (!readAll(px.data(), (size_t)rowBytes * h)) return 0;
        err.clear();
        const bool tracked = t[2] > 0 && std::isfinite(t[0]) && std::isfinite(t[1]) && std::isfinite(t[2]);
        std::string list = search(s, px.data(), w, h, rowBytes, tracked ? t[0] : 0, tracked ? t[1] : 0, tracked ? t[2] : 0, err);
        std::string line = "{\"n\":" + std::to_string(n) + ",\"faces\":" + list + (err.empty() ? "" : ",\"error\":\"" + err + "\"") + "}\n";
        if (!writeAll(outFd, line)) return 0;
    }
}

}  // namespace faces
