OPS = [
    # Mo dau: ten de tai in dam
    ("sub", "Đề tài 134 \"Xây dựng website", "Đề tài 134 \"Xây dựng website quản lý khách sạn du lịch biển\"",
     "Đề tài 134 **\"Xây dựng website quản lý khách sạn du lịch biển\"**"),
    # 2.1 BFD
    ("set", "Biểu đồ phân cấp chức năng chia hệ thống",
     "Biểu đồ phân cấp chức năng chia hệ thống thành bảy nhóm chức năng nằm cùng một cấp ngay dưới nút gốc: quản lý đặt phòng và lưu trú, "
     "quản lý dịch vụ khách sạn, quản lý buồng phòng, quản lý tài chính – kế toán, quản lý khách hàng, quản lý danh mục và cấu hình, quản trị "
     "hệ thống. Nhánh quản trị hệ thống chỉ gồm nhiệm vụ kỹ thuật và phân quyền (quản lý tài khoản, phân quyền người dùng, khóa / mở khóa tài "
     "khoản, xem nhật ký hệ thống); quản lý phòng, cấu hình giá, đồng bộ OTA là nghiệp vụ danh mục kinh doanh nên được tách thành nhánh quản lý "
     "danh mục và cấu hình; trợ lý AI hỗ trợ khách nên thuộc nhánh quản lý khách hàng. Tên mỗi chức năng được viết theo dạng động từ + đối tượng. "
     "Biểu đồ nhóm theo nghiệp vụ chứ không theo người dùng; vai trò nào dùng chức năng nào được thể hiện ở các biểu đồ use case."),
    # 2.2 UC tong quat
    ("set", "Biểu đồ tổng quát gồm mười chức năng chính",
     "Biểu đồ tổng quát được vẽ trong khung hệ thống «Hệ thống quản lý khách sạn Sóng Xanh Resort», gồm mười một chức năng chính và "
     "chức năng Đăng nhập. Khách vãng lai chỉ xem, tìm phòng và đăng ký tài khoản, không cần đăng nhập; khách hàng kế thừa khách vãng lai. "
     "Người dùng là người có tài khoản, tác nhân Người dùng nối trực tiếp với Đăng nhập; khách hàng, lễ tân, nhân viên buồng phòng, kế toán "
     "và quản trị viên đều kế thừa Người dùng nên mọi chức năng của các tác nhân này đều phải đăng nhập trước, không cần vẽ thêm quan hệ "
     "«include» từ từng chức năng tới Đăng nhập. Vai trò được phân theo đúng nghiệp vụ khách sạn: lễ tân làm thủ tục nhận phòng, trả phòng, "
     "trực tiếp thu tiền và xuất hóa đơn khi khách trả phòng (check-out); kế toán không thu tiền mà đối soát doanh thu, xem và xuất báo cáo "
     "doanh thu, lãi lỗ. Các chức năng phụ như chatbot, trợ lý AI được thể hiện ở các biểu đồ use case phân rã và đặc tả."),
    # 2.3
    ("sub", "Ba nhóm nghiệp vụ chính của biểu đồ phân cấp",
     "Chức năng nào cần đăng nhập thì «include» Đăng nhập; chỉ xem, tìm phòng và đăng ký tài khoản là không cần đăng nhập.",
     "Tên phân hệ được ghi ở phía trên cùng bên trong khung hệ thống của mỗi biểu đồ. Giống biểu đồ tổng quát, tác nhân Người dùng nối "
     "trực tiếp với Đăng nhập và các tác nhân người kế thừa Người dùng, nên các biểu đồ phân rã không vẽ quan hệ «include» tới Đăng nhập; "
     "chỉ xem, tìm phòng và đăng ký tài khoản là không cần đăng nhập."),
    # 2.3.1
    ("set", "Khách hàng tìm và xem phòng (không cần đăng nhập)",
     "Khách hàng tìm và xem phòng (không cần đăng nhập), đặt phòng, hủy đơn và thanh toán; khi hủy đơn đã cọc, hệ thống hoàn cọc theo "
     "chính sách («extend»). Thanh toán có hai loại (tổng quát hóa): đặt cọc qua VNPay khi đặt phòng và thanh toán khi trả phòng tại quầy. "
     "Lễ tân làm thủ tục nhận phòng (check-in) và trả phòng (check-out); trả phòng luôn kèm thanh toán khi trả phòng («include»): lễ tân "
     "thu số tiền còn lại và xuất hóa đơn cho khách. Khách hàng và lễ tân kế thừa Người dùng nên các chức năng trên đều phải đăng nhập."),
    # 2.3.2
    ("sub", "Khách hàng đặt dịch vụ (spa, nhà hàng",
     "Các chức năng đều «include» Đăng nhập; khách hàng và lễ tân kế thừa Người dùng, quản trị viên kế thừa lễ tân.",
     "Khách hàng và lễ tân kế thừa Người dùng nên phải đăng nhập trước khi dùng các chức năng này; quản trị viên kế thừa lễ tân."),
    # 2.3.3
    ("sub", "Nhân viên buồng phòng xem danh sách phòng cần dọn",
     "Các chức năng chính đều «include» Đăng nhập; nhân viên buồng phòng và lễ tân kế thừa Người dùng.",
     "Nhân viên buồng phòng và lễ tân kế thừa Người dùng nên phải đăng nhập trước khi dùng các chức năng trên."),
    # 2.4
    ("sub", "Mục này đặc tả hai use case",
     "Mọi chức năng của khách hàng và nhân viên đều «include» Đăng nhập:",
     "Khách hàng và nhân viên kế thừa Người dùng (nối trực tiếp với Đăng nhập) nên mọi chức năng của họ đều yêu cầu đăng nhập:"),
    ("sub", "Use case gom các kênh trao đổi giữa khách và resort", "(đều «include» Đăng nhập)", "(đều phải đăng nhập)"),
    ("sub", "Use case gom các chức năng quản trị tài chính của kế toán", "Các chức năng đều «include» Đăng nhập.",
     "Kế toán phải đăng nhập trước khi dùng các chức năng này."),
    # 2.7.2
    ("set", "Trạng thái phòng phản ánh chu trình vận hành",
     "Tên các trạng thái được ghi thống nhất theo một cách: tên trong mã nguồn (tiếng Anh) kèm nghĩa tiếng Việt. Trạng thái phòng phản ánh "
     "chu trình vận hành: AVAILABLE (sẵn sàng) → BOOKED (đã đặt, giữ chỗ) → OCCUPIED (có khách) → NOT_READY (cần dọn) → CLEANING (đang dọn) "
     "→ INSPECTING (chờ kiểm, khi bật kiểm phòng) → AVAILABLE. Khi khách đặt phòng và đặt cọc thành công, phòng được giữ chỗ (BOOKED) trong "
     "khoảng ngày của đơn; trước khi lưu đơn, hệ thống khóa dòng phòng (SELECT ... FOR UPDATE) rồi kiểm tra trùng lịch với các đơn đang giữ "
     "chỗ, nên người khác không thể đặt trùng (overbooking) phòng đó trong cùng khoảng ngày. Phòng chỉ chuyển sang có khách qua sự kiện "
     "check-in từ trạng thái giữ chỗ; nếu đơn bị hủy hoặc khách không đến, phòng trở lại sẵn sàng. Sự cố được đánh dấu khóa phòng đưa phòng "
     "sang MAINTENANCE (đang sửa); khi kỹ thuật cập nhật xử lý xong, phòng trở lại sẵn sàng. Hệ thống không cho nhận phòng khi phòng chưa dọn xong."),
    # 2.8
    ("sub", "Biểu đồ tuần tự được vẽ theo mô hình Boundary",
     "số thứ tự thông điệp trong mỗi nhánh được đánh tiếp từ bước ngay trước khung.",
     "số thứ tự thông điệp được đánh phân cấp theo nhánh để không bị trùng: luồng chính đánh 1, 2, 3...; khung alt bắt đầu ở bước n thì "
     "nhánh thứ nhất đánh na.1, na.2..., nhánh thứ hai đánh nb.1, nb.2... (ví dụ 9a.1 và 9b.1); khung opt đánh n.1, n.2...; khung lồng "
     "trong một nhánh được đánh thêm một cấp (ví dụ 7a.3a.1, 7a.3b.1)."),
    ("sub", "Khách chưa đăng nhập bấm «Đặt phòng»", "(khung opt, bước 2 - 3)", "(khung opt, bước 2.1 - 2.2)"),
    # 4.1
    ("range", "Bộ 2.072 ca kiểm thử tự động ở mục 3.4", "Về kỹ năng, nhóm đã vận dụng", [
        "Đề tài **\"Xây dựng website quản lý khách sạn du lịch biển\"** đã hoàn thành mục tiêu đặt ra: xây dựng được một website chạy được "
        "trên dữ liệu gần thực tế, phục vụ sáu nhóm người dùng (khách vãng lai, khách hàng, lễ tân, buồng phòng, kế toán, quản trị viên). "
        "Các kết quả cụ thể như sau.",
        "- Quản lý trọn vòng đời một lượt lưu trú: tìm và đặt phòng trực tuyến, đặt cọc qua VNPay, đặt dịch vụ kèm đơn, khai báo lưu trú "
        "trực tuyến, nhận - trả phòng, dọn phòng, đánh giá sau kỳ nghỉ; hủy đơn và hoàn cọc theo chính sách số giờ còn lại; đặt phòng theo đoàn, đổi ngày, đổi phòng.",
        "- Bảo đảm các quy tắc nghiệp vụ quan trọng ở tầng dữ liệu và giao dịch: không trùng phòng, không vượt lượt mã giảm giá khi nhiều "
        "người đặt cùng lúc, không nhận phòng khi chưa dọn hoặc chưa khai báo lưu trú, khách không đến thì giữ cọc và trả phòng về trống.",
        "- Quản trị tài chính: chi phí vận hành, lãi lỗ tháng theo nguyên tắc dồn tích, so sánh lãi lỗ cùng kỳ giữa các năm, kế hoạch năm, "
        "dự báo doanh thu theo phương pháp đặt thêm (pickup), hiệu quả theo hạng phòng, xuất Excel chi tiết từng khoản thu chi; ca thu ngân, "
        "sổ quỹ và đối soát giao dịch VNPay.",
        "- Trợ lý AI phân tích lãi lỗ dùng mô hình Claude (mặc định Claude Haiku 5.5, khoảng vài trăm đồng mỗi lần phân tích), chỉ gửi số "
        "tổng, không gửi thông tin cá nhân của khách; bản phân tích được lưu theo tháng và báo cáo vẫn hiển thị khi AI lỗi.",
        "- Đồng bộ hai chiều lịch phòng với Booking.com và Airbnb qua iCal: ngày đã bán trên kênh bị khóa trên website, lượt đặt trùng lịch "
        "được cảnh báo ngay cho lễ tân, lượt đặt từ kênh được ghi nhận thành đơn để làm thủ tục như đơn thường.",
        "- Nhân sự và điều hành: phân ca trực, chấm công tự động, tính lương theo ngày công, đối chiếu chuyên cần; bảng điều hành cho ban "
        "quản lý (việc cần xử lý, sơ đồ phòng theo tầng, công suất, lãi lỗ); lễ tân gọi điện nhắc khách đến và nhắc chuyển cọc; xử lý khách "
        "ở quá hạn và gia hạn lưu trú với tiền các đêm ở thêm tính rõ từng đêm.",
        "- Chăm sóc khách: trợ lý Sóng hiểu nhu cầu khách (cảnh nhìn, ngày ở, số người, ngân sách) và hiện đúng các phòng phù hợp, câu chưa "
        "hiểu được Claude trả lời ngắn trong trần chi phí; gợi ý phòng theo sở thích kèm dự báo thời tiết và kế hoạch từng ngày; trang Khách "
        "nói gì với ảnh / video, thả tim, bình luận, chia sẻ; hồ sơ khách tự lên hạng, điểm thưởng có hạn sử dụng; tự động trả lời đánh giá theo từ khóa.",
        "- Kiểm duyệt nội dung hai lớp: bộ lọc luật (đường link, số điện thoại, chuỗi gõ bừa, từ cấm do quản trị viên tự thêm) chặn những gì "
        "chắc chắn, phần còn lại được Claude đọc theo ngữ cảnh; lời chê thật vẫn được đăng, AI gợi ý thêm từ cấm để lớp luật tự học.",
        "- Kiểm phòng bằng ảnh với hai lớp AI: mô hình deep learning YOLO11n chạy ngay trong ứng dụng Java (ONNX Runtime, khoảng 100 - 300 ms "
        "mỗi ảnh) xóa ngay ảnh có người, nhắc kiểm lại đồ khách cũ để quên; Claude chấm theo danh sách kiểm 7 hạng mục và chỉ ra việc cần làm "
        "lại; phòng đạt đủ điều kiện được tự duyệt; trang đo độ chính xác so sánh kết luận của AI với người kiểm.",
        "- Bảo mật và phân quyền: phân quyền theo 5 vai trò trên từng đường dẫn, khóa tạm tài khoản khi nhập sai mật khẩu liên tiếp, mã OTP "
        "cho cổng quản trị, chống tấn công CSRF, nhật ký hệ thống ghi lại các thao tác thay đổi dữ liệu.",
        "- Về kỹ thuật: ứng dụng Spring Boot theo kiến trúc phân lớp (hơn 46.000 dòng Java, 61 bảng dữ liệu), quản lý thay đổi CSDL bằng tệp "
        "migration, giao diện hai ngôn ngữ Việt - Anh, bộ dữ liệu mô phỏng khoảng 16 tháng vận hành.",
        "- Về kiểm thử: 2.072 ca kiểm thử tự động ở các cấp đơn vị, tích hợp, đồng thời và hệ thống (mục 3.4, Bảng 3.4) đều đạt, cho thấy các "
        "yêu cầu chức năng đặc tả ở chương I đã được cài đặt và hoạt động đúng, kể cả các tình huống nhiều người thao tác cùng lúc.",
        "- Về kỹ năng: nhóm đã vận dụng quy trình phân tích thiết kế hướng đối tượng và UML vào một bài toán có nhiều tác nhân, xây dựng ứng "
        "dụng Spring Boot theo kiến trúc phân lớp, tích hợp cổng thanh toán và dịch vụ AI bên ngoài, viết kiểm thử tự động ở nhiều mức và "
        "chuẩn bị quy trình triển khai với migration CSDL.",
    ], "Đề tài đã xây dựng được website"),
    # 4.2
    ("range", "- Thanh toán VNPay mới chạy ở môi trường thử nghiệm", "- Kiểm duyệt nội dung và chấm ảnh phòng bằng AI", [
        "- Thanh toán VNPay mới chạy ở môi trường thử nghiệm, chưa đối soát với sao kê thật; đồng bộ Booking.com / Airbnb qua iCal phụ thuộc "
        "chu kỳ đọc lịch của kênh (thường vài giờ) nên vẫn có khoảng hở có thể bán trùng.",
        "- Các chức năng AI phụ thuộc dịch vụ Claude API bên ngoài (cần Internet, phát sinh chi phí theo token) và chưa được đo độ chính xác "
        "trên dữ liệu thật của resort; mô hình điểm mốc YOLO11n-pose chưa được huấn luyện trên ảnh phòng thật nên các luật chăn, gối, khăn chưa chạy.",
        "- Dự báo dựa vào dữ liệu cùng kỳ năm trước nên năm đầu vận hành có độ tin cậy thấp; báo cáo lãi lỗ là báo cáo quản trị nội bộ, không "
        "thay thế sổ sách kế toán theo chuẩn mực.",
        "- Một số biểu mẫu chỉ kiểm tra dữ liệu ở trình duyệt; nếu bỏ qua bước này hệ thống hiện trang lỗi chung thay vì thông báo dễ hiểu.",
        "- Chấm công dựa trên thao tác trên cổng quản trị; lương chưa tính hệ số ca đêm, ngày lễ, bảo hiểm và thuế thu nhập cá nhân.",
        "- Chưa có ứng dụng di động riêng; khách chưa tự xin gia hạn lưu trú trên website mà phải liên hệ lễ tân.",
    ]),
]

ACCESS = " (truy cập ngày 14/12/2026)"
for url in ["https://www.omg.org/spec/UML/2.5.1", "https://docs.spring.io/spring-boot/",
            "https://docs.spring.io/spring-security/reference/", "https://hibernate.org/orm/documentation/6.5/",
            "https://www.thymeleaf.org/documentation.html", "https://dev.mysql.com/doc/refman/8.0/en/",
            "https://sandbox.vnpayment.vn/apis/", "https://docs.anthropic.com/", "https://www.drawio.com/doc/"]:
    pass
REFS = [("[5] ", "https://www.omg.org/spec/UML/2.5.1"), ("[6] ", "https://docs.spring.io/spring-boot/"),
        ("[7] ", "https://docs.spring.io/spring-security/reference/"), ("[8] ", "https://hibernate.org/orm/documentation/6.5/"),
        ("[9] ", "https://www.thymeleaf.org/documentation.html"), ("[10] ", "https://dev.mysql.com/doc/refman/8.0/en/"),
        ("[11] ", "https://sandbox.vnpayment.vn/apis/"), ("[12] ", "https://docs.anthropic.com/"), ("[13] ", "https://www.drawio.com/doc/")]
for pre, url in REFS:
    OPS.append(("sub", pre, url, url + ACCESS))

TABLE_AFTER = "Ví dụ ca kiểm thử đồng thời với mã giảm giá"
TABLE_INTRO = ("Bảng 3.4 trình bày một số kịch bản kiểm thử tiêu biểu cho từng cấp độ (đơn vị, tích hợp, đồng thời, hệ thống) kèm kết quả. "
               "Các ca trong bảng được chạy lại ngày 16/12/2026 bằng lệnh mvn test (11 lớp kiểm thử, 153 ca), tất cả đều đạt.")
TABLE_CAPTION = "Bảng 3.4. Kịch bản kiểm thử tiêu biểu theo cấp độ và kết quả"
TABLE_SOURCE = "(Nguồn: Nhóm thực hiện tổng hợp từ kết quả chạy kiểm thử)"
TABLE_WIDTHS = [760, 1080, 3060, 2780, 1000]
TABLE_HEAD = ["Mã", "Cấp độ", "Kịch bản và dữ liệu vào", "Kết quả mong đợi", "Kết quả thực tế"]
TABLE_ROWS = [
    ["DV01", "Đơn vị", "Tính tiền phòng giá 500.000 đ/đêm, phụ thu cuối tuần 40%, ở 4 đêm từ thứ Năm",
     "Giá từng đêm: 500.000; 700.000; 700.000; 500.000 đ (chỉ đêm thứ Sáu, thứ Bảy bị phụ thu)", "Đạt"],
    ["DV02", "Đơn vị", "Tính tỷ lệ hoàn cọc khi hủy trước giờ nhận phòng 72 giờ, 71 giờ, 23 giờ",
     "Hoàn lần lượt 100%, 50%, 0% theo chính sách mặc định", "Đạt"],
    ["DV03", "Đơn vị", "Tính tiền cọc 30% cho đơn 1.234.567 đ; tiền cọc 100% cho cùng đơn",
     "Cọc 371.000 đ (làm tròn lên hàng nghìn); cọc 100% không vượt tổng tiền", "Đạt"],
    ["DV04", "Đơn vị", "Mã giảm giá cố định 500.000 đ áp cho đơn 200.000 đ",
     "Số tiền giảm bằng 200.000 đ, không vượt tổng tiền đơn", "Đạt"],
    ["DV05", "Đơn vị", "Kết quả VNPay trả về bị sửa số tiền sau khi đã ký (vnp_Amount = 100)",
     "Báo sai chữ ký, không ghi nhận tiền cọc vào đơn", "Đạt"],
    ["TH01", "Tích hợp", "Khách chưa đăng nhập mở trang đặt phòng, sau đó đăng nhập",
     "Chuyển về trang đăng nhập; đăng nhập xong quay lại đúng trang đặt phòng đang dở", "Đạt"],
    ["TH02", "Tích hợp", "Đặt phòng trùng ngày với một đơn đã có của phòng đó",
     "Form báo lỗi phòng không còn trống, không tạo đơn thứ hai", "Đạt"],
    ["TH03", "Tích hợp", "Nhập sai mật khẩu 5 lần liên tiếp, sau đó nhập đúng mật khẩu",
     "Tài khoản bị khóa tạm, mật khẩu đúng cũng bị từ chối; hết thời gian khóa thì đăng nhập được", "Đạt"],
    ["TH04", "Tích hợp", "Lễ tân hoàn cọc qua VNPay: lần 1 VNPay trả thành công, lần 2 VNPay từ chối hoặc sai chữ ký",
     "Lần 1 đơn được đánh dấu đã hoàn kèm mã giao dịch; lần 2 đơn không bị đánh dấu đã hoàn", "Đạt"],
    ["TH05", "Tích hợp", "Lễ tân đánh dấu khách không đến cho đơn đã cọc",
     "Giữ lại tiền cọc, trả phòng về trống, đơn sau của khách hiện cảnh báo", "Đạt"],
    ["DT01", "Đồng thời", "10 khách cùng đặt một phòng, cùng khoảng ngày, cùng một thời điểm",
     "Chỉ 1 khách thành công, 9 khách nhận thông báo hết phòng, CSDL chỉ có 1 đơn", "Đạt"],
    ["DT02", "Đồng thời", "6 khách cùng dùng lượt cuối cùng của một mã giảm giá",
     "Chỉ 1 khách được giảm giá, số lượt đã dùng không vượt giới hạn", "Đạt"],
    ["HT01", "Hệ thống", "Khách vãng lai tìm phòng trống từ ngày +20 đến +22, chưa đăng nhập",
     "Kết quả tìm kiếm có phòng của kịch bản", "Đạt"],
    ["HT02", "Hệ thống", "Trang chi tiết phòng: 2 đêm × 350.000 đ + combo 399.000 đ; nhập mã HANHTRINH10",
     "Hiển thị tổng 1.099.000 VND; mã hợp lệ, giảm 109.900 đ", "Đạt"],
    ["HT03", "Hệ thống", "Khách thứ hai đặt cùng phòng, cùng ngày +20 → +22 với khách đầu",
     "Ở lại trang xác nhận, báo phòng đang có đơn chờ xác nhận và giờ phòng trống trở lại", "Đạt"],
    ["HT04", "Hệ thống", "Nhân viên xác nhận đơn rồi làm thủ tục check-in; khách mở lại đơn",
     "Đơn «Đã nhận phòng», phòng chuyển «Đang sử dụng»; khách không còn nút hủy đơn", "Đạt"],
]
