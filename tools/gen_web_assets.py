# PlatformIO pre-скрипт: упаковывает веб-клиент (clients/web) в gzip и кладёт в src/web_assets.h,
# чтобы мост отдавал ПОЛНЫЙ интерфейс прямо на http://bmpcc.local/ (то же, что программы для Mac/Windows/Android).
#
# Для моста клиент собирается В ОДИН ФАЙЛ (esbuild из tools/web-bundle, стили — внутрь index.html): браузер грузил
# 13 файлов параллельно, каждое соединение держало до 5,7 КБ неподтверждённых данных, и при свободных ~35 КБ памяти
# две вкладки разом вешали Wi-Fi моста (проверено 30.11). Нет esbuild (npm install в tools/web-bundle) — по-старому, модулями.
Import("env")  # noqa: F821
import gzip, hashlib, pathlib, subprocess, tempfile

root = pathlib.Path(env["PROJECT_DIR"])  # noqa: F821
web = root / "clients" / "web"
JS = "application/javascript; charset=utf-8"
HTML = "text/html; charset=utf-8"

esbuild = root / "tools" / "web-bundle" / "node_modules" / ".bin" / "esbuild"
assets = []   # (путь, mime, байты)
bundle = None
if esbuild.exists():
    with tempfile.TemporaryDirectory() as tmp:
        out = pathlib.Path(tmp) / "app.bundle.js"
        r = subprocess.run([str(esbuild), str(web / "app.js"), "--bundle", "--format=iife", "--minify", "--target=es2020",
                            "--charset=utf8", "--log-level=warning", f"--outfile={out}"], capture_output=True, text=True)
        if r.returncode == 0:
            bundle = out.read_bytes()
        else:
            print("web bundle FAILED, serving modules:", r.stderr[-400:])
if bundle:
    css = (web / "style.css").read_text(encoding="utf-8")
    html = (web / "index.html").read_text(encoding="utf-8")
    html = html.replace('<link rel="stylesheet" href="style.css">', "<style>" + css + "</style>")
    html = html.replace('<script type="module" src="app.js"></script>', '<script src="app.bundle.js" defer></script>')
    assert "app.bundle.js" in html and "<style>" in html, "index.html: не найдены ссылки на style.css / app.js"
    assets.append(("index.html", HTML, html.encode("utf-8")))
    assets.append(("app.bundle.js", JS, bundle))
else:
    assets.append(("index.html", HTML, (web / "index.html").read_bytes()))
    assets.append(("style.css", "text/css; charset=utf-8", (web / "style.css").read_bytes()))
    assets += [(f.name, JS, f.read_bytes()) for f in sorted(web.glob("*.js"))]
assets += [(f.name, "image/svg+xml", f.read_bytes()) for f in sorted(web.glob("*.svg"))]   # схемы (подключение nRF24)
assets += [("cams/" + f.name, "image/png", f.read_bytes()) for f in sorted((web / "cams").glob("*.png"))]   # мініатюри камер

etag = hashlib.sha1(b"".join(a[2] for a in assets)).hexdigest()[:16]   # браузер переспрашивает — отвечаем 304 без тела
lines = ["// Сгенерировано tools/gen_web_assets.py из clients/web — не править руками.", "#pragma once", "#include <Arduino.h>", "",
         f'#define WEB_ASSETS_ETAG "\\"{etag}\\""', ""]
table = []
total = 0
for i, (name, mime, raw) in enumerate(assets):
    data = gzip.compress(raw, 9, mtime=0)
    total += len(data)
    lines.append(f"static const uint8_t WEB_{i}[] PROGMEM = {{{','.join(str(b) for b in data)}}};")
    table.append(f'  {{"/{name}", "{mime}", WEB_{i}, {len(data)}}}')
lines += ["", "struct WebAsset { const char* path; const char* mime; const uint8_t* data; size_t len; };",
          "static const WebAsset WEB_ASSETS[] = {", ",\n".join(table), "};",
          f"static const size_t WEB_ASSET_COUNT = {len(assets)};", f"// всего {total} байт (gzip)", ""]
out = root / "src" / "web_assets.h"
text = "\n".join(lines)
if not out.exists() or out.read_text() != text:
    out.write_text(text)
    print(f"web_assets.h: {len(assets)} файлов{' (клиент одним файлом)' if bundle else ''}, {total} байт gzip, ETag {etag}")
