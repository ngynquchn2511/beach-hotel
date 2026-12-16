"""Chep use case cua chu du an sang docs/sua-theo-gv, ghi ten phan he trong khung, bo include -> Dang nhap."""
import html
import re
import sys

src, dst, title = sys.argv[1], sys.argv[2], sys.argv[3]
s = open(src, encoding="utf-8").read()

cells = {}
for m in re.finditer(r'<mxCell ([^>]*?)/?>', s):
    a = m.group(1)
    i = re.search(r'\bid="([^"]+)"', a).group(1)
    v = re.search(r'\bvalue="([^"]*)"', a)
    cells[i] = (html.unescape(html.unescape(v.group(1))) if v else "", a)
login = {i for i, (v, a) in cells.items() if v == "Đăng nhập"}

removed = 0
for i, (v, a) in cells.items():
    t = re.search(r'\btarget="([^"]+)"', a)
    if "include" in v and t and t.group(1) in login:
        pat = re.compile(r'\s*<mxCell id="' + re.escape(i) + r'"(?:[^>]*/>|.*?</mxCell>)', re.S)
        s, n = pat.subn("", s, count=1)
        removed += n

# khung he thong: o hinh chu nhat fillColor=none, value rong
frame = [i for i, (v, a) in cells.items() if "fillColor=none" in a and "vertex" in a]
assert len(frame) == 1, frame
fid = frame[0]
s = re.sub(r'(<mxCell id="' + re.escape(fid) + r'"[^>]*?)value="[^"]*"', lambda m: m.group(1) + 'value="' + html.escape(title) + '"', s, count=1)
# chu ten khung nam o tren cung ben trong
open(dst, "w", encoding="utf-8").write(s)
print(f"{dst}: bo {removed} include, khung={fid}")
