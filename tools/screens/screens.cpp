// Екрани моста на комп’ютері: справжній код src/ui_engine.cpp + src/display_ui.cpp, без плати.
// Збірка й запуск — make.sh; на виході кадри 320×240 у форматі RGB (по 3 байти на піксель).
#include "Arduino.h"
uint32_t g_now = 1000000;
#include "ui_engine.cpp"
#include "display_ui.cpp"

CameraState g_cam;
volatile uint32_t g_httpBusyUntil = 0; volatile bool g_bleScanning = false; volatile uint32_t g_heapLow = 0;
static WifiLink fakeLink = WifiLink::Connected; static bool fakeHead = true; static bool fakeAp = false; static std::string fakeReason;
String wifiName() { return "bmpcc"; } const String& wifiKey() { static String k("bmpcc-bridge"); return k; }
String bridgeIp() { return fakeAp ? "192.168.4.1" : "192.168.1.50"; }
String wifiSavedSsid() { return fakeAp ? "" : "Studio"; }
String wifiStaIp() { return fakeLink == WifiLink::Connected ? "192.168.1.50" : ""; }
String wifiApIp() { return fakeLink == WifiLink::Connected ? "" : "192.168.4.1"; }
WifiLink wifiLinkState() { return fakeLink; }
const char* wifiReasonText() { return fakeReason.c_str(); }
int wifiRssi() { return -51; }
void wifiSave(const String&, const String&) {} void wifiForget() {} void wifiSetName(const String&) {}
int wifiScanResults(WifiNet* o, int) {
  const struct { const char* n; int r; bool open; } L[] = {{"Studio", -48, false}, {"Hall 2.4", -56, false}, {"Office", -63, false}, {"Guest", -70, true}, {"Camera-net", -79, false}, {"Reception", -82, false}};
  int k = 0; for (auto& e : L) { strlcpy(o[k].ssid, e.n, 33); o[k].rssi = (int16_t)e.r; o[k].open = e.open; k++; } return k;
}
const char* cameraModel() { return "Pocket Cinema Camera 4K"; }
const char* cameraProtocol() { return "1.7"; }
uint8_t cameraStatusFlags() { return 0x3F; }
bool cameraSend(const bmd::Packet&) { return true; } bool cameraSubmitPin(uint32_t) { return true; } void cameraForgetPairing() {}
bool storeText(uint8_t, uint8_t, char* o, size_t n) { strlcpy(o, "245cm", n); return true; }
bool ptzPresent() { return fakeHead; } bool ptzReady() { return fakeHead; }
bool extrasLockActive() { return false; }
bool camRecordToggle() { return true; } bool camAutoFocus() { return true; } bool camAutoIris() { return true; } bool camIsoStep(int) { return true; }
bool camShutterStep(int) { return true; } bool camWbStep(int) { return true; } bool camIrisStep(int) { return true; } bool camTintStep(int) { return true; }
bool camFocusStep(float) { return true; } bool camSetFocus(float) { return true; } bool camSetZoomSpeed(float) { return true; }

static fz::State fakeFz; static fz::Phase fakePhase = fz::U_IDLE; static int fakePct = 0;    // блок FZ-1
namespace fz { const State& state() { return fakeFz; } bool updating() { return fakePhase > U_IDLE && fakePhase < U_DONE; } Phase updPhase() { return fakePhase; } int updPct() { return fakePct; } }

static std::string outDir;
static void shot(const char* name, bool overlay = false) {
  const uint32_t keep = g_now;
  updateSnap(); formatValues(); ui::g_frameMs = g_now;
  std::vector<uint8_t> rgb;
  for (int s = 0; s < ui::STRIPS; s++) {
    ui::Canvas cv(&ui::spr, 0, s * ui::STRIP_H, ui::W, ui::STRIP_H);
    renderScene(cv);
    const uint16_t* p = (const uint16_t*)ui::spr.getPointer();
    for (int i = 0; i < ui::W * ui::STRIP_H; i++) { const uint16_t c = (uint16_t)((p[i] >> 8) | (p[i] << 8)); rgb.push_back((c >> 11) * 255 / 31); rgb.push_back(((c >> 5) & 63) * 255 / 63); rgb.push_back((c & 31) * 255 / 31); }
  }
  const std::string f = outDir + "/" + name + (S.lang ? "-en" : "-uk") + ".rgb";
  FILE* h = fopen(f.c_str(), "wb"); if (!h) { perror(f.c_str()); exit(1); }
  fwrite(rgb.data(), 1, rgb.size(), h); fclose(h);
  g_now = keep; (void)overlay;
}
// Час 1,2 с: бігучі рядки стоять на початку, спалахи й переходи вже згасли; для «Відомостей» — година роботи
static void page(Page p) {
  s_page = p; s_pageT0 = 0; s_msgUntil = 0; s_confirm = false; for (int i = 0; i < 4; i++) s_flashT0[i] = 0;
  g_now = p == Page::Info ? 5025000 : 1200; s_tickerT0 = 0;
  ui::g_stats.fps = 15.2f; ui::g_stats.tilesSent = 3; ui::g_stats.tilesTotal = 100;
}
int main(int argc, char** argv) {
  outDir = argc > 1 ? argv[1] : ".";
  ui::spr.createSprite(ui::W, ui::STRIP_H);
  buildKeypad(); buildKeys();
  s_calValid = true;
  for (int lang = 0; lang < 2; lang++) {
    S.lang = (uint8_t)lang; S.bright = 200; S.dimIdx = 2; s_tgl[0] = 0; s_tgl[1] = 0; s_tgl[2] = 1;
    g_cam.ble = BleState::Connected; strcpy(g_cam.cameraName, "Pocket Cinema Camera 4K"); g_cam.lastError[0] = 0;
    g_cam.iso = 800; g_cam.shutterAngleX100 = -1; g_cam.shutterSpeed = 50; g_cam.wbKelvin = 5600; g_cam.wbTint = 10; g_cam.apertureAV = 2 * log2f(4.0f); g_cam.focusNorm = 0.42f;
    fakeLink = WifiLink::Connected; fakeAp = false; fakeHead = true; fakeReason = "";
    s_tickerT0 = g_now; s_barFrom = s_barTo = C_DGREEN; g_cam.recording = false;
    page(Page::Main); shot("main");
    g_cam.recording = true; g_now = 1300; shot("main-rec"); g_cam.recording = false;
    page(Page::Menu); shot("menu");
    page(Page::Lens); s_toolsMask = 1; shot("lens"); s_toolsMask = 0;
    page(Page::Settings); shot("settings");
    page(Page::Info); shot("info");
    page(Page::WifiStatus); shot("wifi");
    fakeLink = WifiLink::Failed; fakeReason = "wrong password"; page(Page::WifiStatus); shot("wifi-bad");
    fakeAp = true; fakeLink = WifiLink::ApOnly; fakeReason = ""; page(Page::WifiStatus); shot("wifi-ap");
    fakeAp = false; fakeLink = WifiLink::Connected;
    s_scanning = false; s_netCount = wifiScanResults(s_nets, MAX_NETS); s_listScroll = 0; page(Page::WifiList); shot("list");
    s_entry = Entry::Pass; strcpy(s_entrySsid, "Studio"); strcpy(s_text, "example-pa"); s_show = true; s_shift = 0; s_sym = 0; buildKeys(); s_hi = B_T_CHAR + 's'; page(Page::Entry); shot("password"); s_hi = B_NONE;
    strcpy(s_pin, "4821"); page(Page::Pin); shot("pin"); s_pin[0] = 0;
    s_calStep = 0; page(Page::Calib); shot("calib");
    page(Page::Help); s_helpScroll = 0; shot("help"); s_help.clear(); s_helpLang = -1;
    g_cam.ble = BleState::Scanning; s_barFrom = s_barTo = 0x4208; page(Page::Main); shot("main-search");
    page(Page::Splash); g_now = 1003300; s_splashT0 = 1000000; shot("splash");
    page(Page::Main); g_otaPct = 63; shot("ota"); g_otaPct = -1;
    fakeFz.present = true; fakeFz.info.got = true; fakeFz.info.fw = 3; strcpy(fakeFz.info.ver, "3.1.2"); fakeFz.info.canInv = true; fakeFz.st.at = 1; fakeFz.st.b[2] = 0x40; fakeFz.st.b[7] = 121; g_cam.ble = BleState::Connected; s_barFrom = s_barTo = C_DGREEN; fakeFz.st.b[8] = 3;   // FZ-1 на зв’язку
    for (int m = 0; m < 3; m++) { fakeFz.info.mode = m; fzWatch(g_now); fzWatch(g_now + 5000); s_msgUntil = 0; page(Page::Main); shot(m == 0 ? "main-fz" : m == 1 ? "main-fz-f" : "main-fz-z"); }
    fakeFz.info.mode = 0; fzWatch(g_now + 6000); fzWatch(g_now + 12000); page(Page::Info); shot("info-fz");
    fakeFz.info.inv[0] = fakeFz.info.inv[1] = true; page(Page::Info); shot("info-fz-rev"); fakeFz.info.inv[1] = false; page(Page::Info); shot("info-fz-rev1"); fakeFz.info.inv[0] = false;
    s_fzNow = s_fzTold = 0; fzWatch(g_now); fzWatch(g_now + 5000); page(Page::Main); s_msgT0 = g_now - 1000; s_msgUntil = g_now + 1000; shot("main-fz-found"); s_msgUntil = 0;
    fakePhase = fz::U_DATA; fakePct = 41; page(Page::Main); shot("fz-update"); fakePhase = fz::U_IDLE;
    fakeFz = {}; s_fzNow = s_fzTold = 0; s_msgUntil = 0;
    confirmAsk(TX("Забути сполучення з камерою?", "Forget the camera pairing?"), nullptr); g_cam.ble = BleState::Connected; s_page = Page::Info; s_pageT0 = 0; g_now = 5025000; s_confirmT0 = 0; shot("confirm"); s_confirm = false;
  }
  return 0;
}
