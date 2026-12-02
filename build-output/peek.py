import io
DIS = r'D:\dsh-pet\android-port\build-output\_olddex\dis.txt'
with io.open(DIS, encoding='utf-8', errors='replace') as f:
    lines = f.readlines()
for n in (406530, 406540, 1585215, 1585370):
    print('----- around', n)
    for i in range(n, n + 22):
        print(i, lines[i].rstrip()[:160])
