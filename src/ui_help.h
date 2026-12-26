#pragma once
// Встроенная справка экрана моста (украинский / English). «# » — заголовок, пустая строка — новый абзац.
static const char HELP_UK[] = R"(# Що це
Міст керує камерою Blackmagic по Bluetooth і передає керування по Wi-Fi на комп’ютер і телефон: програми BMPCC Control (Mac, Windows, Android) або сторінка http://bmpcc.local у браузері.

# Головний екран
REC / STOP — почати й зупинити запис. Камера по Bluetooth не повідомляє, чи йде запис, тому кнопка показує останню команду.
AF — одноразовий автофокус. A-IRIS — одноразова автодіафрагма (лише об’єктиви з електронним керуванням).
ISO, витримка (або кут затвора), баланс білого, діафрагма: «−» і «+», утримання — швидко. Жовтий спалах — значення щойно змінилося.
Рядок стану: зелена точка — камера підключена, три точки — пошук, помаранчева — камера чекає PIN. Праворуч по черзі ім’я моста й адреса.

# Фокус і зум
Повзунок фокуса й кроки «<< < > >>», AF. W / T — утримуйте, щоб змінювати фокусну відстань. TINT — відтінок балансу білого. Зебра, фокус-асист і псевдоколір вмикаються на екранах камери.
Фокус, діафрагма й зум працюють лише з об’єктивами з електронним керуванням.

# Wi-Fi
Мережі — список мереж поруч, «*» — з паролем. Оберіть мережу й введіть пароль: клавіша підсвічується під пальцем, символ вводиться, коли відпускаєте палець.
Якщо мережі немає, міст за 20 с сам вмикає власну точку BMPCC-Bridge (пароль bmpcc-bridge, адреса 192.168.4.1).
Міст працює лише в мережах 2,4 ГГц.

# Параметри
Яскравість, автозатемнення без дотиків, поворот екрана на 180°, інверсія кольорів, заставка під час запуску, калібрування сенсора (торкніться 4 хрестиків нігтем або стилусом) і мова.

# Відомості
Ім’я моста в мережі (торкніться, щоб змінити; діє після перезавантаження), адреса, мережа й сигнал, MAC, камера, пам’ять, швидкість екрана. Кнопки: забути сполучення з камерою, перезавантажити міст.

# Перше підключення камери
На камері: Setup → Bluetooth → On. Камера покаже 6-значний PIN — введіть його на екрані моста. Ключ запам’ятовується, далі міст підключається сам.
Камера тримає лише одне Bluetooth-з’єднання: відключіть телефонні програми.
Кнопка BOOT на платі: утримання 3 с — скинути сполучення з камерою.

# Комп’ютер і телефон
Програми BMPCC Control самі знаходять міст у мережі (ім’я bmpcc.local, служба mDNS або перебір адрес). Там — усі параметри протоколу Blackmagic: об’єктив, відео, звук, монітор, колір, запис, слейт, батарея.

# Сумісність
Перевірено: Pocket Cinema Camera 4K. За даними Blackmagic: Pocket 6K / 6K G2 / 6K Pro, Cinema Camera 6K, URSA Mini Pro, URSA Broadcast. Камери без Bluetooth (Studio, Micro) не підтримуються.
)";

static const char HELP_EN[] = R"(# What it is
The bridge controls a Blackmagic camera over Bluetooth and hands control to computers and phones over Wi-Fi: the BMPCC Control apps (Mac, Windows, Android) or http://bmpcc.local in a browser.

# Main screen
REC / STOP — start and stop recording. The camera does not report over Bluetooth whether it is recording, so the button shows the last command.
AF — one-shot autofocus. A-IRIS — one-shot auto iris (electronic lenses only).
ISO, shutter speed (or angle), white balance, iris: "−" and "+", hold for fast steps. A yellow flash means the value has just changed.
Status bar: green dot — camera connected, three dots — searching, orange — the camera is waiting for a PIN. On the right: the bridge name and address in turn.

# Focus & zoom
Focus slider and steps "<< < > >>", AF. W / T — hold to zoom. TINT — white balance tint. Zebra, focus assist and false color are switched on the camera's displays.
Focus, iris and zoom work only with electronically controlled lenses.

# Wi-Fi
Networks — nearby networks, "*" means a password. Pick one and type the password: the key under your finger lights up, the character is entered when you lift the finger.
Without a network the bridge starts its own access point BMPCC-Bridge in 20 s (password bmpcc-bridge, address 192.168.4.1).
2.4 GHz networks only.

# Settings
Brightness, auto-dim without touches, screen flip 180°, invert colors, boot splash, touch calibration (touch 4 crosses with a nail or stylus) and language.

# Info
The bridge network name (tap to rename; applies after reboot), address, network and signal, MAC, camera, memory, display speed. Buttons: forget the camera pairing, reboot the bridge.

# First camera connection
On the camera: Setup → Bluetooth → On. The camera shows a 6-digit PIN — enter it on the bridge screen. The key is remembered and the bridge reconnects by itself.
The camera keeps a single Bluetooth connection: disconnect phone apps.
BOOT button on the board: hold 3 s to clear the camera pairing.

# Computers and phones
The BMPCC Control apps find the bridge on the network by themselves (bmpcc.local, mDNS service or address scan). They expose the full Blackmagic protocol: lens, video, audio, monitoring, color, recording, slate, battery.

# Compatibility
Tested: Pocket Cinema Camera 4K. According to Blackmagic: Pocket 6K / 6K G2 / 6K Pro, Cinema Camera 6K, URSA Mini Pro, URSA Broadcast. Cameras without Bluetooth (Studio, Micro) are not supported.
)";
