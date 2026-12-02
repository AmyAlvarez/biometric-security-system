
package com.biometric.biometric_web;

import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;

@Controller
public class FaceLoginController {

    @GetMapping("/face-login")
    public String showFaceLogin() {
        return "face-login";
    }
}
