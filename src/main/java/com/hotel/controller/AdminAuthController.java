package com.hotel.controller;

import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;

@Controller
public class AdminAuthController {

    @GetMapping("/admin")
    public String loginPage() {
        return "admin/login";
    }

    // Go "/admin/" (co dau / cuoi) -> truoc day 404 "No static resource admin" (hoac 403 khi dang dang nhap
    // tai khoan khach): Spring Boot 3 khong tu khop dau / cuoi nua, nen chuyen ve dung "/admin"
    @GetMapping("/admin/")
    public String trailingSlash() {
        return "redirect:/admin";
    }
}
