package com.example.autocrawlerdatasetgenerator.controller;

import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;

@Controller
public class CatalogPageController {
    @GetMapping("/catalog")
    public String catalogHome() {
        return "forward:/catalog/index.html";
    }
}
