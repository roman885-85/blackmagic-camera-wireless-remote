# -*- coding: utf-8 -*-
# FZ-1 · английский выпуск: копии листов с заменой каждой украинской строки на английскую из en.txt (FZ_LANG=en python3 build.py …)
import io, os, re, shutil, tokenize
CY = re.compile("[А-Яа-яЁёІіЇїЄєҐґ]"); SKIP = ("en.py", "build.py", "parts.py", "check.py")


def table(d):
    q = [l for l in open(d + "/en.txt", encoding="utf-8").read().split("\n") if l and not l.startswith("#")]; assert len(q) % 2 == 0, "en.txt: непарное число строк"; return dict(zip(q[::2], q[1::2]))


def strings(s):
    """строковые литералы: (начало, конец, текст); f-строка — целиком, в любом Python 3"""
    off = [0]
    for l in s.split("\n"): off.append(off[-1] + len(l) + 1)
    at = lambda p: off[p[0] - 1] + p[1]; deep = 0; a = 0
    for t in tokenize.generate_tokens(io.StringIO(s).readline):
        n = tokenize.tok_name[t.type]
        if n == "FSTRING_START": a = a if deep else at(t.start); deep += 1
        elif n == "FSTRING_END": deep -= 1; k = at(t.end); yield from () if deep else [(a, k, s[a:k])]
        elif n == "STRING" and not deep: yield at(t.start), at(t.end), t.string


def make(d, out):
    """d — папка листов, out — куда сложить английские копии"""
    T = table(d); os.makedirs(out, exist_ok=True); miss = []; used = set()
    for f in sorted(os.listdir(d)):
        if not f.endswith(".py") or f in SKIP: continue
        s = open(d + "/" + f, encoding="utf-8").read(); o = []; k = 0
        for a, b, x in strings(s):
            if x in T: o += [s[k:a], T[x]]; k = b; used.add(x)
            elif CY.search(x) and f != "fzdoc.py" and not x.startswith('"""'): miss.append(f + ": " + x[:120])
        open(out + "/" + f, "w", encoding="utf-8").write("".join(o) + s[k:])
    if miss: raise SystemExit("нет английского в en.txt:\n" + "\n".join(sorted(set(miss))))
    if set(T) - used: print("лишние строки в en.txt:", len(set(T) - used), sorted(set(T) - used)[:5])
    return out
