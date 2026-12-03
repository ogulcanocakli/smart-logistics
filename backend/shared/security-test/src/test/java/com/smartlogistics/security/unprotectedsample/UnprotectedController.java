package com.smartlogistics.security.unprotectedsample;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/** Yetki annotation'i OLMAYAN endpoint: uygulama baslamamali. */
@RestController
public class UnprotectedController {

    @GetMapping("/oops")
    public String oops() {
        return "anyone logged in can call me";
    }
}
