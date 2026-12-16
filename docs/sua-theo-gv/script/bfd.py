"""Ve lai BFD (Hinh 2.1) theo nhan xet GV, cung kieu ban chu du an tu ve."""
import sys
from xml.sax.saxutils import escape

OUT = sys.argv[1]
ROOT = "HỆ THỐNG QUẢN LÝ KHÁCH SẠN<br>SÓNG XANH RESORT"
GROUPS = [
    ("Quản lý đặt phòng và lưu trú", ["Tìm phòng", "Xem danh sách phòng", "Đặt phòng", "Đặt cọc",
                                      "Hủy đơn đặt phòng", "Hoàn cọc", "Nhận phòng", "Trả phòng"]),
    ("Quản lý dịch vụ khách sạn", ["Thêm dịch vụ mới", "Sửa thông tin dịch vụ", "Loại bỏ dịch vụ",
                                   "Đặt dịch vụ", "Xác nhận dịch vụ", "Hủy dịch vụ", "Xem danh sách dịch vụ"]),
    ("Quản lý buồng phòng", ["Dọn phòng", "Kiểm tra đồ dùng phòng", "Cập nhật tình trạng phòng",
                             "Báo cáo sự cố", "Xử lý sự cố", "Quản lý đồ thất lạc"]),
    ("Quản lý tài chính – kế toán", ["Quản lý ca thu ngân", "Quản lý sổ quỹ", "Lập báo cáo doanh thu",
                                     "Đối soát doanh thu", "Lập báo cáo tiền hao hụt", "Lập báo cáo lãi lỗ",
                                     "Thu tiền", "Xuất hóa đơn cho khách hàng"]),
    ("Quản lý khách hàng", ["Xem lịch sử đặt phòng", "Gửi / phản hồi liên hệ",
                            "Đánh giá & kiểm duyệt đánh giá", "Tư vấn khách qua trợ lý AI"]),
    ("Quản lý danh mục & cấu hình", ["Quản lý phòng", "Quản lý hạng phòng", "Cấu hình giá phòng",
                                     "Quản lý mã giảm giá", "Đồng bộ lịch Booking.com / Airbnb"]),
    ("Quản trị hệ thống", ["Quản lý tài khoản", "Phân quyền người dùng", "Khóa / mở khóa tài khoản",
                           "Xem nhật ký hệ thống"]),
]

F = "fontFamily=Arial;fontColor=#000000;"
S_ROOT = F + "rounded=0;whiteSpace=wrap;html=1;fillColor=#FFFFFF;strokeColor=#000000;strokeWidth=1;fontSize=18;"
S_GRP = F + "rounded=0;whiteSpace=wrap;html=1;fillColor=#FFFFFF;strokeColor=#000000;strokeWidth=1;fontStyle=1;fontSize=14;spacingLeft=3;spacingRight=3;"
S_LEAF = F + "rounded=0;whiteSpace=wrap;html=1;fillColor=#FFFFFF;strokeColor=#000000;fontSize=13;align=left;spacingLeft=4;spacingRight=2;"
S_LINE = "endArrow=none;html=1;rounded=0;strokeColor=#000000;strokeWidth=1;"
S_LINE_B = "endArrow=none;html=1;rounded=0;strokeColor=#000000;strokeWidth=1.5;"

cells = []
nid = [0]


def new_id():
    nid[0] += 1
    return f"c{nid[0]}"


def box(x, y, w, h, text, style):
    cells.append(f'<mxCell id="{new_id()}" value="{escape(text, {chr(34): "&quot;"})}" style="{style}" vertex="1" parent="1">'
                 f'<mxGeometry x="{x}" y="{y}" width="{w}" height="{h}" as="geometry"/></mxCell>')


def line(x1, y1, x2, y2, style=S_LINE):
    cells.append(f'<mxCell id="{new_id()}" value="" style="{style}" edge="1" parent="1">'
                 f'<mxGeometry relative="1" as="geometry"><mxPoint x="{x1}" y="{y1}" as="sourcePoint"/>'
                 f'<mxPoint x="{x2}" y="{y2}" as="targetPoint"/></mxGeometry></mxCell>')


GW, GH, GAP = 190, 50, 22
LW, LH, PITCH = 166, 41, 56
GY, BAR_Y = 150, 120
n = len(GROUPS)
total = n * GW + (n - 1) * GAP
RW = 460
rx = (total - RW) / 2
box(rx, 20, RW, 60, ROOT, S_ROOT)
line(total / 2, 80, total / 2, BAR_Y, S_LINE_B)
centers = [i * (GW + GAP) + GW / 2 for i in range(n)]
line(centers[0], BAR_Y, centers[-1], BAR_Y, S_LINE_B)
for i, (name, leaves) in enumerate(GROUPS):
    gx = i * (GW + GAP)
    line(centers[i], BAR_Y, centers[i], GY, S_LINE_B)
    box(gx, GY, GW, GH, name, S_GRP)
    spine = gx + 9
    lx = gx + 20
    ys = [GY + GH + 17 + k * PITCH for k in range(len(leaves))]
    line(spine, GY + GH, spine, ys[-1] + LH / 2)
    for y, leaf in zip(ys, leaves):
        box(lx, y, LW, LH, leaf, S_LEAF)
        line(spine, y + LH / 2, lx, y + LH / 2)

xml = ('<mxfile host="Electron"><diagram id="bfd" name="Phân cấp chức năng"><mxGraphModel grid="1" gridSize="10" '
       'page="1" background="#FFFFFF"><root><mxCell id="0"/><mxCell id="1" parent="0"/>'
       + "".join(cells) + "</root></mxGraphModel></diagram></mxfile>")
open(OUT, "w", encoding="utf-8").write(xml)
print("ok", OUT)
