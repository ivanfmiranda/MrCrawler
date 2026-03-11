package com.example.autocrawlerdatasetgenerator.controller;

import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;

@Controller
public class AdminPageController {
    @GetMapping("/admin/legacy")
    public String adminLegacy() {
        return "forward:/admin/index.html";
    }
}
