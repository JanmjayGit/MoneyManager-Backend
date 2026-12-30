package com.janmjay.expansetracker.controller;

import com.janmjay.expansetracker.dto.AuthDTO;
import com.janmjay.expansetracker.dto.ProfileDTO;
import com.janmjay.expansetracker.service.ProfileService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Map;


@RestController
@org.springframework.web.bind.annotation.RequestMapping("/api/v1.0")
@RequiredArgsConstructor
public class ProfileController {

    private final ProfileService profileService; // injecting profile service

    public record ForgotPassword(String email) {}
    public record ResetPassword(String token, String newPassword) {}

    @PostMapping("/forgot-password")
    public ResponseEntity<Void> forgotPassword(@RequestBody ForgotPassword request) {
        profileService.requestReset(request.email());
        return ResponseEntity.accepted().build();
    }

    @PostMapping("/reset-password")
    public ResponseEntity<Void> resetPassword(@RequestBody ResetPassword request) {
        profileService.resetPassword(request.token(), request.newPassword());
        return ResponseEntity.noContent().build();
    }

    public record PasswordChange(String currentPassword, String newPassword) {}

    @PutMapping("/profile/password")
    public ResponseEntity<Void> changePassword(@RequestBody PasswordChange change) {
        profileService.changePassword(change.currentPassword(), change.newPassword());
        return ResponseEntity.noContent().build();
    }

    @ExceptionHandler(org.springframework.web.server.ResponseStatusException.class)
    public ResponseEntity<Map<String, String>> profileError(org.springframework.web.server.ResponseStatusException ex) {
        return ResponseEntity.status(ex.getStatusCode()).body(Map.of("message", ex.getReason()));
    }

    @PostMapping("/register")
    public ResponseEntity<ProfileDTO> registerProfile(@RequestBody ProfileDTO profileDTO){
        ProfileDTO registeredProfile = profileService.registerProfile(profileDTO);
        return ResponseEntity.status(HttpStatus.CREATED).body(registeredProfile);
    }

    @GetMapping("/activate")
    public ResponseEntity<String> activateProfile(@RequestParam String token){
        boolean isActivated = profileService.activateProfile(token);
        if(isActivated){
            return ResponseEntity.ok("Profile activated successfully");
        }else{
            return ResponseEntity.status(HttpStatus.NOT_FOUND).body("Activation Token nor found or already activated");
        }
    }


    @PostMapping("/login")
    public ResponseEntity<Map<String, Object>> Login(@RequestBody AuthDTO authDTO){
        try{
            if(!profileService.isAccountActive(authDTO.getEmail())){

                return ResponseEntity.status(HttpStatus.FORBIDDEN)
                        .body(Map.of("message", "Account is not active. Please activate your account first"));
            }
            Map<String,Object> response = profileService.authenticateAndGenerateToken(authDTO);
            return ResponseEntity.ok(response);
        }catch (Exception e){
            return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                    .body(Map.of("message", e.getMessage()));
        }
    }

    @GetMapping("/profile")
    public ResponseEntity<ProfileDTO> getPublicProfile(){
        ProfileDTO profile = profileService.getPublicProfile(null);
        return ResponseEntity.ok(profile);
    }

}
