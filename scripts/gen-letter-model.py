# Sinh mo hinh "chu ke tiep" cho bo loc go bay (SpamTextFilter): dem so lan chu B dung sau chu A trong van ban that
# cua du an (messages tieng Anh + tieng Viet bo dau, cau danh gia mau 7 ngon ngu, ten bien Java tach camelCase).
# '^' = dau tu, '$' = cuoi tu. Ket qua: src/main/resources/spam/letter-model.txt (28 dong x 28 so).
# Chay lai tu thu muc goc du an: python scripts/gen-letter-model.py
import collections
import glob
import re
import unicodedata

ALPHA = '^abcdefghijklmnopqrstuvwxyz$'


def strip(s):
    s = unicodedata.normalize('NFD', s.lower())
    s = ''.join(c for c in s if unicodedata.category(c) != 'Mn')
    return s.replace('đ', 'd').replace('ß', 'ss')


cnt = collections.Counter()


def feed(text, minlen):
    for w in re.findall(r'[a-z]+', strip(text)):
        if len(w) >= minlen:
            w = '^' + w + '$'
            for i in range(len(w) - 1):
                cnt[w[i:i + 2]] += 1


for p in ['src/main/resources/messages_en.properties', 'src/main/resources/messages.properties',
          'src/main/java/com/hotel/config/demo/DemoTexts.java']:
    feed(open(p, encoding='utf-8').read(), 2)
for p in sorted(glob.glob('src/main/java/**/*.java', recursive=True)):
    for part in re.findall(r'[A-Z]?[a-z]{4,}', open(p, encoding='utf-8').read()):
        feed(part, 4)

with open('src/main/resources/spam/letter-model.txt', 'w', encoding='utf-8', newline='\n') as f:
    f.write('# Sinh boi scripts/gen-letter-model.py - dong = chu dung truoc, cot = chu dung sau, thu tu ' + ALPHA + '\n')
    for a in ALPHA:
        f.write(' '.join(str(cnt[a + b]) for b in ALPHA) + '\n')
print('ok', sum(cnt.values()), 'cap chu')
