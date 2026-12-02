"""Disassemble named code objects out of a pyc and write UTF-8 text.

The console is GBK so Chinese source strings turn to mojibake when printed; every
write in this project goes to a file with encoding="utf-8" instead of stdout.
"""

import dis
import io
import marshal
import sys

PYC = r"D:\dsh-pet\_extract\pyc3\pet.context_menus.registry.pyc"


def load(path):
    with open(path, "rb") as fh:
        return marshal.loads(fh.read()[16:])


def walk(co, path=""):
    yield path or co.co_name, co
    for c in co.co_consts:
        if hasattr(c, "co_code"):
            yield from walk(c, (path + "." if path else "") + c.co_name)


def main():
    want = sys.argv[1].split(",") if len(sys.argv) > 1 else []
    out = sys.argv[2] if len(sys.argv) > 2 else r"D:\dsh-pet\android-port\build-output\reg_dis.txt"
    root = load(PYC)
    buf = io.StringIO()
    for name, co in walk(root, root.co_name):
        if want and not any(w in name for w in want):
            continue
        buf.write("\n===== %s (line %d, %d consts) =====\n"
                  % (name, co.co_firstlineno, len(co.co_consts)))
        for c in co.co_consts:
            if isinstance(c, str) and len(c) < 400:
                buf.write("  CONST %r\n" % c)
        f = io.StringIO()
        dis.dis(co, file=f)
        buf.write(f.getvalue())
    with open(out, "w", encoding="utf-8") as fh:
        fh.write(buf.getvalue())
    print("wrote", out, len(buf.getvalue()), "chars")


if __name__ == "__main__":
    main()
