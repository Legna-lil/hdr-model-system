package com.hdr.backend.controller;

import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;

/**
 * History-mode Vue routes need the SPA entry point on a hard refresh.
 * API and asset requests are not matched here, so unknown /api paths stay 404.
 */
@Controller
public class WebUiController {

    @GetMapping({
            "/",
            "/login",
            "/register",
            "/dashboard",
            "/recognition",
            "/models",
            "/datasets",
            "/datasets/{datasetId}",
            "/training",
            "/monitor",
            "/users",
            "/statistics",
            "/profile"
    })
    public String forwardToIndex() {
        return "forward:/index.html";
    }
}
