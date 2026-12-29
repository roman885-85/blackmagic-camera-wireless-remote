# BMPCC Control — програми й вебсторінка · apps and web page

Керування камерою Blackmagic через [міст на ESP32](../README.md). Тут два незалежні клієнти:

| Тека | Що це |
|---|---|
| `app/` | програми для Mac, Windows і Android: Kotlin + Compose, спільний код у `app/shared` |
| `web/` | вебсторінка, яку роздає сам міст; без фреймворків, JavaScript-модулі |
| `tools/` | імітатор моста, прошивки для вкладки «Оновлення» (`fw-pack.sh`), малюнки камер, ключ підпису для Android |

Спільне в них лише знання протоколу: `web/protocol.js`. З нього створюється таблиця параметрів для програм (`app/tools/gen-params.mjs` → `ParamTable.kt`).

- Як користуватися програмою — [інструкція](../docs/app/app.uk.md).
- Як зібрати й перевірити — [збірка](../docs/build.uk.md).
- Як програма говорить із мостом — [будова](../docs/how-it-works.uk.md).

```
./build.sh test                             # перевірки
./build.sh mac                              # також windows, android, all; результат — у dist/
node tools/mock-bridge.mjs 8788             # імітатор моста
```

## English

Control of a Blackmagic camera through [the ESP32 bridge](../README.en.md). There are two independent clients: `app/` holds the apps for Mac, Windows and Android (Kotlin + Compose, the shared code is in `app/shared`), and `web/` holds the web page served by the bridge itself. The only thing they share is the knowledge of the protocol in `web/protocol.js`.

How to use the app: [guide](../docs/app/app.en.md). How to build and test: [building](../docs/build.en.md). How the app talks to the bridge: [how it works](../docs/how-it-works.en.md).
