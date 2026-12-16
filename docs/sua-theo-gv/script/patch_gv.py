"""Sua BaoCao-DoAn.docx theo nhan xet GV: thay anh, sua chu, them bang kich ban kiem thu, them ngay truy cap TLTK."""
import re
import shutil
import sys
import zipfile
from xml.sax.saxutils import escape

from PIL import Image

SRC, DST, IMGDIR = sys.argv[1], sys.argv[2], sys.argv[3]

z = zipfile.ZipFile(SRC)
files = {n: z.read(n) for n in z.namelist()}
doc = files["word/document.xml"].decode("utf-8")

# ---------- anh ----------
IMAGES = {
    "image3.png": "phan-cap-chuc-nang", "image4.png": "uc0-tong-quat", "image5.png": "ucn1-dat-phong-luu-tru",
    "image6.png": "ucn2-dich-vu", "image7.png": "ucn3-buong-phong", "image8.png": "uc8-cham-soc-khach",
    "image9.png": "uc7-lai-lo-ai", "image17.png": "tt-phong", "image21.png": "sq02-dat-phong",
    "image22.png": "sq04-huy-don-hoan-coc", "image23.png": "sq08-tra-phong", "image24.png": "sq09-dat-spa",
    "image25.png": "sq15-lai-lo-ai",
}
rels = files["word/_rels/document.xml.rels"].decode("utf-8")
rid_of = {}
for r in re.findall(r"<Relationship [^>]+>", rels):
    t = re.search(r'Target="media/([^"]+)"', r)
    if t:
        rid_of[t.group(1)] = re.search(r'Id="([^"]+)"', r).group(1)
for media, name in IMAGES.items():
    png = f"{IMGDIR}/{name}.png"
    files["word/media/" + media] = open(png, "rb").read()
    w, h = Image.open(png).size
    rid = rid_of[media]
    m = re.search(r'<w:drawing>(?:(?!</w:drawing>).)*?r:embed="' + rid + r'".*?</w:drawing>', doc, re.S)
    d = m.group(0)
    cx = int(re.search(r'<wp:extent cx="(\d+)"', d).group(1))
    cy_old = int(re.search(r'<wp:extent cx="\d+" cy="(\d+)"', d).group(1))
    cy = round(cx * h / w)
    d2 = d.replace(f'cy="{cy_old}"', f'cy="{cy}"')
    doc = doc.replace(d, d2)
    print(f"anh {media} <- {name}.png  cy {cy_old} -> {cy}")

# ---------- doan van ----------
PARA = re.compile(r"<w:p[ >](?:(?!<w:p[ >]).)*?</w:p>", re.S)


def ptext(p):
    return "".join(re.findall(r"<w:t[^>]*>([^<]*)</w:t>", p)).replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", '"')


def body_paras():
    start = doc.index("<w:body>")
    return [(m.start() + start, m.end() + start, m.group(0)) for m in PARA.finditer(doc[start:])]


def find_para(prefix):
    hits = [x for x in body_paras() if ptext(x[2]).startswith(prefix) and "TOC" not in x[2][:300]]
    assert len(hits) == 1, (prefix, len(hits))
    return hits[0]


def runs(text, rpr):
    out = []
    for i, part in enumerate(re.split(r"\*\*", text)):
        if not part:
            continue
        r = rpr
        if i % 2 == 1:
            r = (rpr.replace("</w:rPr>", "<w:b/></w:rPr>") if rpr else "<w:rPr><w:b/></w:rPr>")
        out.append(f'<w:r>{r}<w:t xml:space="preserve">{escape(part)}</w:t></w:r>')
    return "".join(out)


def build(p_template, text):
    ppr = re.search(r"<w:pPr>.*?</w:pPr>", p_template, re.S)
    ppr = ppr.group(0) if ppr else ""
    rpr = re.search(r"<w:r>(?:<w:rPr>(.*?)</w:rPr>)?", p_template, re.S)
    rpr_inner = rpr.group(1) if rpr and rpr.group(1) else ""
    rpr_inner = re.sub(r"<w:b/>|<w:bCs/>", "", rpr_inner)
    rpr_xml = f"<w:rPr>{rpr_inner}</w:rPr>" if rpr_inner else ""
    return f"<w:p>{ppr}{runs(text, rpr_xml)}</w:p>"


def check_plain(p):
    styles = set(re.findall(r"<w:rPr>(.*?)</w:rPr>", p, re.S))
    if len(styles) > 1:
        print("  ! doan co nhieu dinh dang run:", ptext(p)[:50], styles)


def set_para(prefix, text):
    global doc
    s, e, p = find_para(prefix)
    check_plain(p)
    doc = doc[:s] + build(p, text) + doc[e:]


def replace_in_para(prefix, old, new):
    global doc
    s, e, p = find_para(prefix)
    t = ptext(p)
    assert t.count(old) == 1, (prefix, old)
    check_plain(p)
    doc = doc[:s] + build(p, t.replace(old, new)) + doc[e:]


def replace_range(first_prefix, last_prefix, texts, template_prefix=None):
    global doc
    s1, _, p1 = find_para(first_prefix)
    _, e2, _ = find_para(last_prefix)
    tpl = find_para(template_prefix)[2] if template_prefix else p1
    doc = doc[:s1] + "".join(build(tpl, t) for t in texts) + doc[e2:]


T = {}
exec(open(sys.argv[4], encoding="utf-8").read(), T)
for op in T["OPS"]:
    kind = op[0]
    if kind == "set":
        set_para(op[1], op[2])
    elif kind == "sub":
        replace_in_para(op[1], op[2], op[3])
    elif kind == "range":
        replace_range(op[1], op[2], op[3], op[4] if len(op) > 4 else None)
    print("ok", kind, op[1][:40])

# ---------- bang kich ban kiem thu ----------
s, e, p = find_para(T["TABLE_AFTER"])
tpl_normal = p
tpl_cap = find_para("Bảng 3.3. Các loại kiểm thử")[2]
tpl_src = [x for x in body_paras() if ptext(x[2]) == "(Nguồn: Nhóm thực hiện tổng hợp)"][-1][2]
tbl33 = doc[doc.index("<w:tbl>", doc.index(tpl_cap)):]
tblpr = re.search(r"<w:tblPr>.*?</w:tblPr>", tbl33, re.S).group(0)
widths = T["TABLE_WIDTHS"]


def cell(text, w, bold=False, center=False):
    jc = '<w:jc w:val="center"/>' if center else ""
    rpr = "<w:rPr><w:b/></w:rPr>" if bold else ""
    return (f'<w:tc><w:tcPr><w:tcW w:w="{w}" w:type="dxa"/></w:tcPr><w:p><w:pPr><w:pStyle w:val="OBang"/>{jc}</w:pPr>'
            f'<w:r>{rpr}<w:t xml:space="preserve">{escape(text)}</w:t></w:r></w:p></w:tc>')


rows = []
hdr = "".join(cell(t, w, True, True) for t, w in zip(T["TABLE_HEAD"], widths))
rows.append(f'<w:tr><w:trPr><w:cantSplit/><w:tblHeader/><w:jc w:val="center"/></w:trPr>{hdr}</w:tr>')
for r in T["TABLE_ROWS"]:
    cs = "".join(cell(t, w, False, i in (0, 1, 4)) for i, (t, w) in enumerate(zip(r, widths)))
    rows.append(f'<w:tr><w:trPr><w:cantSplit/><w:jc w:val="center"/></w:trPr>{cs}</w:tr>')
grid = "".join(f'<w:gridCol w:w="{w}"/>' for w in widths)
tblpr2 = re.sub(r'<w:tblW [^>]*/>', '<w:tblW w:w="0" w:type="auto"/>', tblpr)
table = f"<w:tbl>{tblpr2}<w:tblGrid>{grid}</w:tblGrid>{''.join(rows)}</w:tbl>"
cap = re.sub(r"<w:bookmark(Start|End)[^>]*/>", "", tpl_cap)
cap = build(cap, T["TABLE_CAPTION"])
src = build(tpl_src, T["TABLE_SOURCE"])
intro = build(tpl_normal, T["TABLE_INTRO"])
doc = doc[:e] + intro + cap + table + src + doc[e:]
print("them bang", len(T["TABLE_ROWS"]), "dong")

files["word/document.xml"] = doc.encode("utf-8")
with zipfile.ZipFile(DST, "w", zipfile.ZIP_DEFLATED) as out:
    for n in z.namelist():
        out.writestr(z.getinfo(n), files[n])
print("xong", DST)
