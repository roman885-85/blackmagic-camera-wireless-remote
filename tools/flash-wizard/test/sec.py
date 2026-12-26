import sys, os; sys.dont_write_bytecode = True; sys.path.insert(0, os.path.dirname(os.path.abspath(__file__))); from chrome import *
c = Chrome(); p = Page(c, lang="uk"); p.go("file://" + sys.argv[1])
print("безпечний контекст:", p.eval("isSecureContext"), "| navigator.serial:", p.eval("'serial' in navigator && typeof navigator.serial.requestPort"), "| crypto.subtle:", p.eval("!!crypto.subtle"), "| DecompressionStream:", p.eval("typeof DecompressionStream"), "|", p.eval("navigator.userAgent"))
print("мова", p.eval("document.documentElement.lang"), "| esptool:", p.eval("typeof globalThis.ESPTOOL?.ESPLoader"), "|", p.eval("document.querySelector('main').innerText")[:200].replace("\n", " / ")); print("помилки:", p.errors)
print(p.eval("navigator.serial.requestPort({filters: []}).then(() => 'порт', e => e.name + ': ' + e.message)")); c.close()
