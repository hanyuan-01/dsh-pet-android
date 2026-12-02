"""Disassemble a named code object out of any pyc, writing UTF-8 to a file."""

import dis
import io
import marshal
import sys


def load(path):
    with open(path, "rb") as fh:
        return marshal.loads(fh.read()[16:])


def walk(co, path=""):
    yield path or co.co_name, co
    for c in co.co_consts:
        if hasattr(c, "co_code"):
            yield from walk(c, (path + "." if path else "") + c.co_name)


def main():
    pyc = sys.argv[1]
    want = sys.argv[2]
    out = sys.argv[3]
    root = load(pyc)
    buf = io.StringIO()
    found = 0
    for name, co in walk(root, root.co_name):
        if want and want not in name:
            continue
        found += 1
        buf.write("\n===== %s (line %d) =====\n" % (name, co.co_firstlineno))
        for c in co.co_consts:
            if isinstance(c, str):
                buf.write("  CONST %r\n" % (c,))
        f = io.StringIO()
        dis.dis(co, file=f)
        buf.write(f.getvalue())
    with open(out, "w", encoding="utf-8") as fh:
        fh.write(buf.getvalue())
    print("found %d, wrote %s (%d chars)" % (found, out, len(buf.getvalue())))


if __name__ == "__main__":
    main()
