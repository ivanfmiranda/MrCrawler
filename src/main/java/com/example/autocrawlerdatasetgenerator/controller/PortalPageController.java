package com.example.autocrawlerdatasetgenerator.controller;

import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;

@Controller
public class PortalPageController {
    @GetMapping("/portal")
    public String portalHome() {
        return "forward:/portal/index.html";
    }
}
