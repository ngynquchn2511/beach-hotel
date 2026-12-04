package com.hotel.entity;

import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

// Cai dat gia & dat coc dung chung cho ca resort - chi co 1 dong (id = 1), admin sua o trang "Giá & đặt cọc".
// Chua co dong nao thi dung gia tri mac dinh (khong phu thu, khong dat coc) -> he thong chay nhu truoc.
@Entity
@Table(name = "pricing_settings")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class PricingSettings {

    public static final long SINGLETON_ID = 1L;

    @Id
    private Long id;

    // Phu thu (%) cho dem thu 6 va dem thu 7 so voi gia ngay thuong cua phong
    @Column(name = "weekend_surcharge_percent", nullable = false)
    private Integer weekendSurchargePercent;

    // Ty le dat coc (%) tren tong tien don khi khach dat online. 0 = khong yeu cau coc
    @Column(name = "deposit_percent", nullable = false)
    private Integer depositPercent;

    // So gio khach phai chuyen coc ke tu luc dat, qua han ma chua coc thi don tu huy
    @Column(name = "deposit_deadline_hours", nullable = false)
    private Integer depositDeadlineHours;

    // Chinh sach hoan coc khi khach huy (tinh theo so gio con lai truoc gio nhan phong):
    //   con >= refundFullHours        -> hoan 100% coc
    //   con >= refundPartialHours     -> hoan refundPartialPercent % coc
    //   con lai                       -> khong hoan
    // Cot cho phep null (dong cai dat tao truoc khi co tinh nang nay) -> dung gia tri mac dinh ben duoi
    public static final int DEFAULT_REFUND_FULL_HOURS = 72;
    public static final int DEFAULT_REFUND_PARTIAL_HOURS = 24;
    public static final int DEFAULT_REFUND_PARTIAL_PERCENT = 50;

    @Column(name = "refund_full_hours")
    private Integer refundFullHours;

    @Column(name = "refund_partial_hours")
    private Integer refundPartialHours;

    @Column(name = "refund_partial_percent")
    private Integer refundPartialPercent;

    // Ma bi mat trong link lich iCal (.ics) cua phong - Google Calendar / Booking.com doc link nay khong can dang nhap.
    // null = chua tao (tu tao khi admin mo trang "Dong bo lich"); admin doi ma neu lo link
    @Column(name = "ical_token", length = 40)
    private String icalToken;

    // Ty gia hien gia quy doi USD cho khach xem trang tieng Anh (VND / 1 USD). null = mac dinh
    public static final int DEFAULT_USD_RATE = 25_400;

    @Column(name = "usd_rate")
    private Integer usdRate;

    // Khach dat online truoc toi da bao nhieu ngay (null = khong gioi han)
    @Column(name = "max_advance_days")
    private Integer maxAdvanceDays;

    // Chi phi: phi cong thanh toan online (% tren tien thu qua VNPay) va chi phi bien doi moi phong-dem co khach
    // (giat la, do dung, nang luong...) - dung cho bao cao lai lo
    @Column(name = "payment_fee_percent", precision = 5, scale = 2)
    private java.math.BigDecimal paymentFeePercent;

    @Column(name = "variable_cost_per_night", precision = 12, scale = 2)
    private java.math.BigDecimal variableCostPerNight;

    // Nang hang phong: uu dai % tren phan chenh lech (null = 0) va tu gui loi moi truoc ngay den (null = tat)
    @Column(name = "upgrade_discount_percent")
    private Integer upgradeDiscountPercent;

    @Column(name = "upgrade_auto_offer")
    private Boolean upgradeAutoOffer;

    // Buong phong don xong phai cho le tan / quan ly kiem moi thanh "sach" (null = khong)
    @Column(name = "housekeeping_inspection")
    private Boolean housekeepingInspection;

    public boolean isInspectionRequired() {
        return Boolean.TRUE.equals(housekeepingInspection);
    }

    // Kiem phong bang anh: AI cham dat (du diem, thay ro giuong + phong tam) thi phong tu sach, khong cho le tan kiem.
    // null = bat (mac dinh), false = tat
    @Column(name = "housekeeping_ai_auto_pass")
    private Boolean housekeepingAiAutoPass;

    // Diem AI toi thieu de tu duyet (null = 85)
    @Column(name = "housekeeping_ai_min_score")
    private Integer housekeepingAiMinScore;

    public boolean isAiAutoPass() {
        return !Boolean.FALSE.equals(housekeepingAiAutoPass);
    }

    public int getAiMinScore() {
        return housekeepingAiMinScore == null ? 85 : housekeepingAiMinScore;
    }

    // Gia khong hoan tien: % giam tien phong (null / 0 = khong ban)
    @Column(name = "non_refundable_percent")
    private Integer nonRefundablePercent;

    public int getEffectiveNonRefundablePercent() {
        return nonRefundablePercent != null && nonRefundablePercent > 0 && getDepositPercent() != null && getDepositPercent() > 0
                ? nonRefundablePercent : 0;
    }

    // Diem thuong het han sau N ngay khong tich / dung diem (null = mac dinh 365, 0 = khong bao gio het han)
    public static final int DEFAULT_POINTS_EXPIRY_DAYS = 365;

    @Column(name = "points_expiry_days")
    private Integer pointsExpiryDays;

    public int getEffectivePointsExpiryDays() {
        return pointsExpiryDays != null ? pointsExpiryDays : DEFAULT_POINTS_EXPIRY_DAYS;
    }

    public int getEffectiveUsdRate() {
        return usdRate != null && usdRate > 0 ? usdRate : DEFAULT_USD_RATE;
    }

    public Integer getRefundFullHours() {
        return refundFullHours != null ? refundFullHours : DEFAULT_REFUND_FULL_HOURS;
    }

    public Integer getRefundPartialHours() {
        return refundPartialHours != null ? refundPartialHours : DEFAULT_REFUND_PARTIAL_HOURS;
    }

    public Integer getRefundPartialPercent() {
        return refundPartialPercent != null ? refundPartialPercent : DEFAULT_REFUND_PARTIAL_PERCENT;
    }

    // Gia thanh vien: khach dang nhap khi dat online duoc giam them % tien phong theo hang (null = 0, tat)
    @Column(name = "member_discount_new")
    private Integer memberDiscountNew;

    @Column(name = "member_discount_regular")
    private Integer memberDiscountRegular;

    @Column(name = "member_discount_vip")
    private Integer memberDiscountVip;

    public int memberDiscountFor(CustomerType type) {
        Integer pct = switch (type == null ? CustomerType.NEW : type) {
            case NEW -> memberDiscountNew;
            case REGULAR -> memberDiscountRegular;
            case VIP -> memberDiscountVip;
        };
        return pct == null ? 0 : pct;
    }

    // Muc cao nhat (de moi khach vang lai dang nhap / dang ky)
    public int getMaxMemberDiscount() {
        return Math.max(memberDiscountFor(CustomerType.NEW), Math.max(memberDiscountFor(CustomerType.REGULAR),
                memberDiscountFor(CustomerType.VIP)));
    }

    public static PricingSettings defaults() {
        return PricingSettings.builder()
                .id(SINGLETON_ID)
                .weekendSurchargePercent(0)
                .depositPercent(0)
                .depositDeadlineHours(24)
                .refundFullHours(DEFAULT_REFUND_FULL_HOURS)
                .refundPartialHours(DEFAULT_REFUND_PARTIAL_HOURS)
                .refundPartialPercent(DEFAULT_REFUND_PARTIAL_PERCENT)
                .build();
    }
}
