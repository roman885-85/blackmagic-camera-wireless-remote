# Майстер прошивання · Flashing wizard

Один файл HTML, який записує прошивку в міст BMPCC або блок FZ-1. Працює у Chrome та Edge на Windows, Mac і Linux, без інтернету й без встановлення програм. Готовий файл — у релізах; як ним користуватися — [«FZ-1 і міст — прошивання»](../../focus-zoom-module/%D0%9F%D0%A0%D0%9E%D0%A8%D0%98%D0%92%D0%90%D0%9D%D0%9D%D0%AF.md).

| Пристрій | Як записує |
|---|---|
| Міст, кабелем USB | esptool-js: завантажувач ESP32, перевірка MD5 |
| Міст, по Wi-Fi | `POST /update` на адресу моста |
| Блок FZ-1, кабелем USB | власний код: завантажувач Nano (STK500v1), 57 600 і 115 200, зі звірянням |

Майстер розпізнає плату й не пише прошивку FZ-1 у міст чи навпаки. Він потрібен для першого запису; далі міст і FZ-1 оновлює сама програма BMPCC Control.

## Зібрати

```
pio run                                                     # у корені проєкту: прошивка моста
python3 tools/flash-wizard/src/build.py tools/flash-wizard/wizard.json flashing-wizard.html
tools/flash-wizard/test/all.sh flashing-wizard.html         # потрібні Google Chrome і Python 3.9+
```

`wizard.json` — які прошивки вкласти, їхні назви й підписи; шляхи — від теки цього файла. Перевірки проходять усі кроки обома мовами на імітаторах плат. Справжніх плат вони не торкаються.

`src/` — сторінка, стилі, код і збирання; `esptool-js/` — бібліотека Espressif (Apache-2.0); `test/` — імітатори й перевірки.

## English

A single HTML file that writes firmware to the BMPCC bridge or the FZ-1 box. It works in Chrome and Edge on Windows, Mac and Linux, without the internet and without installing anything. The ready file is in the releases; how to use it is described in [“FZ-1 and the bridge — flashing”](../../focus-zoom-module/FLASHING.md).

The commands above build it: first the bridge firmware, then the page itself from `wizard.json`, which lists the firmware files, their names and captions. The tests go through all the steps in both languages with simulators of the boards; no real board is touched.

The wizard is for the first time; after that the BMPCC Control app updates the bridge and FZ-1 by itself.
