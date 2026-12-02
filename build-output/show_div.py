import marshal

d = open(r'D:\dsh-pet\_extract\pyc3\pet.divination.quotes.pyc', 'rb').read()
c = marshal.loads(d[16:])


def show(obj, depth=0, label='root'):
    pad = '  ' * depth
    if hasattr(obj, 'co_code'):
        print(f'{pad}{label}: CODE {obj.co_name}')
        for k in obj.co_consts:
            show(k, depth + 1, 'const')
        return
    if isinstance(obj, tuple):
        print(f'{pad}{label}: tuple[{len(obj)}]')
        if depth < 4:
            for it in obj[:3]:
                show(it, depth + 1, 'item')
        return
    if isinstance(obj, list):
        print(f'{pad}{label}: list[{len(obj)}]')
        if depth < 4:
            for it in obj[:3]:
                show(it, depth + 1, 'item')
        return
    print(f'{pad}{label}: {type(obj).__name__} {repr(obj)[:120]}')


show(c)
