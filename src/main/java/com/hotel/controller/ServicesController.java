package com.hotel.controller;

import com.hotel.entity.Airport;
import com.hotel.entity.Booking;
import com.hotel.entity.DivingTour;
import com.hotel.entity.VehicleType;
import com.hotel.security.CustomUserDetails;
import com.hotel.service.BookingService;
import com.hotel.service.DivingTourService;
import com.hotel.service.ServiceOrderService;
import com.hotel.service.TransferRateService;
import com.hotel.util.PaginationUtil;
import com.hotel.util.Pager;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;

import java.time.LocalDate;
import java.util.List;

// Trang gioi thieu dich vu them (tour lan bien, dua don san bay) - ai cung xem duoc.
// Dat dich vu thuc hien o trang chi tiet don phong (dich vu luon gan voi 1 don)
@Controller
public class ServicesController {

    private final DivingTourService divingTourService;
    private final TransferRateService transferRateService;
    private final BookingService bookingService;
    private final ServiceOrderService serviceOrderService;

    public ServicesController(DivingTourService divingTourService, TransferRateService transferRateService,
                              BookingService bookingService, ServiceOrderService serviceOrderService) {
        this.divingTourService = divingTourService;
        this.transferRateService = transferRateService;
        this.bookingService = bookingService;
        this.serviceOrderService = serviceOrderService;
    }

    private com.hotel.service.FacilityReservationService facilityService;
    private com.hotel.service.SpaPackageService spaPackageService;

    @org.springframework.beans.factory.annotation.Autowired
    void setFacility(com.hotel.service.FacilityReservationService facilityService, com.hotel.service.SpaPackageService spaPackageService) {
        this.facilityService = facilityService;
        this.spaPackageService = spaPackageService;
    }

    // So tour moi trang o muc "Tour lan bien" (luoi 3 cot)
    static final int TOURS_PER_PAGE = 6;

    @GetMapping("/services")
    public String services(@RequestParam(defaultValue = "1") int page,
                           @RequestParam(required = false) @org.springframework.format.annotation.DateTimeFormat(iso = org.springframework.format.annotation.DateTimeFormat.ISO.DATE) LocalDate date,
                           Model model) {
        // Den tu ke hoach ngay (thoi tiet): nut dat spa / ban mang theo ngay do (bo qua ngay da qua)
        if (date != null && !date.isBefore(LocalDate.now())) {
            model.addAttribute("facDate", date);
        }
        Pager<DivingTour> tourPager = Pager.of(divingTourService.findActive(), page, TOURS_PER_PAGE);
        model.addAttribute("tourPager", tourPager);
        model.addAttribute("tours", tourPager.items());
        model.addAttribute("airports", Airport.values());
        model.addAttribute("vehicles", VehicleType.values());
        model.addAttribute("rates", transferRateService.priceTable());
        model.addAttribute("tourLeadHours", ServiceOrderService.TOUR_LEAD_HOURS);
        model.addAttribute("transferLeadHours", ServiceOrderService.TRANSFER_LEAD_HOURS);
        // Spa & nha hang: goi dang ban, diem khach cham, gop y tieu bieu
        if (facilityService != null && spaPackageService != null) {
            model.addAttribute("spaPackages", spaPackageService.active());
            model.addAttribute("spaRatings", facilityService.spaRatings());
            model.addAttribute("restaurantRating", facilityService.restaurantRating());
            model.addAttribute("testimonials", facilityService.featuredFeedback(3));
            var spaSlots = com.hotel.service.FacilityReservationService.SPA_SLOTS;
            model.addAttribute("spaHours", spaSlots.get(0) + " - " + spaSlots.get(spaSlots.size() - 1));
        }
        return "services";
    }

    // Nut "Dat tour nay" o trang /services (thuoc /customer/** nen bat buoc dang nhap, xong quay lai day).
    // Khach co 1 don con dat dich vu duoc -> mo thang form dat tour cua don do (chon san tour);
    // nhieu don -> chon don; chua co don nao -> goi y dat phong
    @GetMapping("/customer/services/tours/{tourId}")
    public String bookTour(@PathVariable Long tourId, @AuthenticationPrincipal CustomUserDetails userDetails,
                           @RequestParam(defaultValue = "1") int page,
                           @RequestParam(required = false) @org.springframework.format.annotation.DateTimeFormat(iso = org.springframework.format.annotation.DateTimeFormat.ISO.DATE) LocalDate date,
                           Model model) {
        DivingTour tour = divingTourService.findActive().stream()
                .filter(t -> t.getId().equals(tourId))
                .findFirst().orElse(null);
        if (tour == null) {
            return "redirect:/services#tour-lan";
        }
        LocalDate today = LocalDate.now();
        List<Booking> bookings = bookingService.findAllForCustomer(userDetails.getUser().getId()).stream()
                .filter(serviceOrderService::canOrderServices)
                .filter(b -> !b.getCheckOutDate().isBefore(today))
                .sorted(java.util.Comparator.comparing(Booking::getCheckInDate))
                .toList();
        // Den tu ke hoach ngay o trang Goi y phong (?date=): uu tien don co ngay do trong thoi gian o, dien san ngay di tour
        if (date != null) {
            List<Booking> covering = bookings.stream()
                    .filter(b -> !date.isBefore(b.getCheckInDate()) && !date.isAfter(b.getCheckOutDate())).toList();
            if (!covering.isEmpty()) {
                bookings = covering;
            }
        }
        String dateParam = date != null ? "&tourDate=" + date : "";
        if (bookings.size() == 1) {
            return "redirect:/customer/bookings/" + bookings.get(0).getId() + "?tourId=" + tourId + dateParam + "#dich-vu";
        }
        model.addAttribute("tourDate", date);
        model.addAttribute("tour", tour);
        Pager<Booking> pager = Pager.of(bookings, page, PaginationUtil.DEFAULT_PAGE_SIZE);
        model.addAttribute("pager", pager);
        model.addAttribute("bookings", pager.items());
        return "customer/choose-booking-for-tour";
    }

    // Nut "Dat lich" (tung goi spa) / "Dat ban" o trang /services. Spa / ban luon gan voi 1 don phong dang o (giong tour):
    // 1 don hop -> mo thang muc Spa & nha hang cua don do, chon san goi + ngay; nhieu don -> chon don; chua co don -> goi y dat phong
    @GetMapping("/customer/services/facility")
    public String bookFacility(@RequestParam(defaultValue = "SPA") com.hotel.entity.FacilityReservation.Kind kind,
                               @RequestParam(required = false) Long packageId,
                               @RequestParam(required = false) @org.springframework.format.annotation.DateTimeFormat(iso = org.springframework.format.annotation.DateTimeFormat.ISO.DATE) LocalDate date,
                               @RequestParam(defaultValue = "1") int page,
                               @AuthenticationPrincipal CustomUserDetails userDetails, Model model) {
        boolean spa = kind == com.hotel.entity.FacilityReservation.Kind.SPA;
        com.hotel.entity.SpaPackage pkg = null;
        if (spa && packageId != null) {
            pkg = spaPackageService.active().stream().filter(p -> p.getId().equals(packageId)).findFirst().orElse(null);
            if (pkg == null) {
                return "redirect:/services#spa-nha-hang";
            }
        }
        LocalDate today = LocalDate.now();
        if (date != null && date.isBefore(today)) {
            date = null;
        }
        List<Booking> bookings = bookingService.findAllForCustomer(userDetails.getUser().getId()).stream()
                .filter(facilityService::canReserve)
                .filter(b -> !b.getCheckOutDate().isBefore(today))
                .sorted(java.util.Comparator.comparing(Booking::getCheckInDate))
                .toList();
        if (date != null) {
            LocalDate d = date;
            List<Booking> covering = bookings.stream()
                    .filter(b -> !d.isBefore(b.getCheckInDate()) && !d.isAfter(b.getCheckOutDate())).toList();
            if (!covering.isEmpty()) {
                bookings = covering;
            }
        }
        if (bookings.size() == 1) {
            StringBuilder url = new StringBuilder("redirect:/customer/bookings/" + bookings.get(0).getId() + "?fac=" + kind);
            if (pkg != null) {
                url.append("&spaPackageId=").append(pkg.getId());
            }
            if (date != null) {
                url.append("&facDate=").append(date);
            }
            return url.append("#spa-nha-hang").toString();
        }
        model.addAttribute("kind", kind);
        model.addAttribute("spaPackage", pkg);
        model.addAttribute("facDate", date);
        Pager<Booking> pager = Pager.of(bookings, page, PaginationUtil.DEFAULT_PAGE_SIZE);
        model.addAttribute("pager", pager);
        model.addAttribute("bookings", pager.items());
        return "customer/choose-booking-for-facility";
    }
}
