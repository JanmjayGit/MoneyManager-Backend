package com.janmjay.expansetracker.service;

import com.janmjay.expansetracker.dto.AuthDTO;
import com.janmjay.expansetracker.dto.ProfileDTO;
import com.janmjay.expansetracker.entity.ProfileEntity;
import com.janmjay.expansetracker.repository.ProfileRepository;
import com.janmjay.expansetracker.util.JwtUtil;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import java.util.LinkedHashMap;
import java.nio.charset.StandardCharsets;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.dao.DataIntegrityViolationException;
import java.util.Map;
import java.util.UUID;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.HexFormat;
import org.springframework.context.ApplicationEventPublisher;

@Service
@RequiredArgsConstructor
public class ProfileService {
    private final ProfileRepository profileRepository;
    private final EmailService emailService;
    private final PasswordEncoder passwordEncoder;
    private final AuthenticationManager authenticationManager;
    private final JwtUtil jwtUtil;
    private final ApplicationEventPublisher events;
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final int RESET_SECONDS = 900;

    @Value("${app.activation.url}")
    private String activationURL;

    @Transactional
    public ProfileDTO registerProfile(ProfileDTO dto) {
        if (dto.getEmail() == null || !dto.getEmail().trim().matches("[^@\\s]+@[^@\\s]+[.][^@\\s]+")
                || dto.getFullName() == null || dto.getFullName().isBlank() || !validPassword(dto.getPassword())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Check your name, email and password.");
        }
        dto.setEmail(dto.getEmail().trim());
        ProfileEntity profile = profileRepository.findByEmail(dto.getEmail()).orElse(null);
        if (profile == null) {
            profile = toEntity(dto);
            profile.setActivationToken(UUID.randomUUID().toString());
            try {
                profileRepository.saveAndFlush(profile);
            } catch (DataIntegrityViolationException ex) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "Check your details or try signing in.", ex);
            }
        } else if (Boolean.TRUE.equals(profile.getIsActive()) ||
                !passwordEncoder.matches(dto.getPassword(), profile.getPassword())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Email already registered. Sign in or check your activation email.");
        } else {
            profile.setActivationToken(UUID.randomUUID().toString());
        }
        String link = activationURL.replaceFirst("(/api/v1[.]0)?/*$", "") + "/api/v1.0/activate?token=" + profile.getActivationToken();
        try {
            emailService.sendEmail(profile.getEmail(), "Activate your Money Manager account",
                    "To activate your account, please click on the link below: " + link);
        } catch (RuntimeException ex) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                    "We couldn’t send the activation email. Please try again later.", ex);
        }
        return toDTO(profile);
    }

    private boolean validPassword(String password) {
        return password != null && !password.isBlank() && password.length() >= 8
                && password.getBytes(StandardCharsets.UTF_8).length <= 72;
    }

    private String digest(String token) {
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash);
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException(ex);
        }
    }

    @Transactional
    public void requestReset(String email) {
        if (email == null || email.isBlank() || email.length() > 255) return;
        ProfileEntity profile = profileRepository.findLockedByEmail(email.trim()).orElse(null);
        if (profile == null || !Boolean.TRUE.equals(profile.getIsActive())) return;
        Instant now = Instant.now();
        // Limit new links to one per account per minute.
        if (profile.getResetExpiresAt() != null &&
                profile.getResetExpiresAt().isAfter(now.plusSeconds(RESET_SECONDS - 60))) return;
        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        String token = HexFormat.of().formatHex(bytes);
        profile.setResetTokenHash(digest(token));
        profile.setResetExpiresAt(now.plusSeconds(RESET_SECONDS));
        events.publishEvent(new ResetMailer.Request(profile.getEmail(), token));
    }

    @Transactional
    public void resetPassword(String token, String replacement) {
        var invalid = new ResponseStatusException(HttpStatus.BAD_REQUEST,
                "This link is invalid or expired. Request a new link.");
        if (token == null || !token.matches("[a-f0-9]{64}")) throw invalid;
        ProfileEntity profile = profileRepository.findByResetTokenHash(digest(token)).orElseThrow(() -> invalid);
        if (!Boolean.TRUE.equals(profile.getIsActive()) || profile.getResetExpiresAt() == null ||
                !profile.getResetExpiresAt().isAfter(Instant.now())) throw invalid;
        replacePassword(profile, replacement);
    }

    @Transactional
    public void changePassword(String current, String replacement) {
        String email = SecurityContextHolder.getContext().getAuthentication().getName();
        ProfileEntity profile = profileRepository.findLockedByEmail(email).orElseThrow();
        if (current == null || !passwordEncoder.matches(current, profile.getPassword())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Current password is incorrect.");
        }
        replacePassword(profile, replacement);
    }

    private void replacePassword(ProfileEntity profile, String replacement) {
        if (!validPassword(replacement) || passwordEncoder.matches(replacement, profile.getPassword())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Choose a different password with at least 8 characters and at most 72 bytes.");
        }
        profile.setPassword(passwordEncoder.encode(replacement));
        profile.setResetTokenHash(null);
        profile.setResetExpiresAt(null);
        profile.setSessionVersion(profile.sessionVersion() + 1);
    }

    public ProfileEntity toEntity(ProfileDTO profileDTO){
        return ProfileEntity.builder()
                .fullName(profileDTO.getFullName())
                .email(profileDTO.getEmail())
                .password(passwordEncoder.encode(profileDTO.getPassword())) // encrypting password and storing in database
                .profileImageUrl(profileDTO.getProfileImageUrl())
                .createdAt(profileDTO.getCreatedAt())
                .updatedAt(profileDTO.getUpdatedAt())
                .build();
    }

    public ProfileDTO toDTO(ProfileEntity profileEntity){
        return ProfileDTO.builder()
                .id(profileEntity.getId())
                .fullName(profileEntity.getFullName())
                .email(profileEntity.getEmail())
                .profileImageUrl(profileEntity.getProfileImageUrl())
                .createdAt(profileEntity.getCreatedAt())
                .updatedAt(profileEntity.getUpdatedAt())
                .build();
    }

    public boolean activateProfile(String activationToken){
        return profileRepository.findByActivationToken(activationToken)
                .map(profile -> {
                    profile.setIsActive(true);
                    profile.setActivationToken(null);
                    profileRepository.save(profile);
                    return true;
                })
                .orElse(false);
    }

    public boolean isAccountActive(String email){
        return profileRepository.findByEmail(email)
                .map(ProfileEntity::getIsActive)
                .orElse(false);

    }

    public ProfileEntity getCurrentProfile(){
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        return profileRepository.findByEmail(authentication.getName())
                .orElseThrow(() -> new UsernameNotFoundException("Profile not found with username: " + authentication.getName()));
    }

    public ProfileDTO getPublicProfile(String email){
        ProfileEntity currentUser = null;
        if(email == null){
            currentUser = getCurrentProfile();
        }else{
            currentUser = profileRepository.findByEmail(email)
                    .orElseThrow(() -> new UsernameNotFoundException("Profile not found with username: " + email));
        }

        return ProfileDTO.builder()
                .id(currentUser.getId())
                .fullName(currentUser.getFullName())
                .email(currentUser.getEmail())
                .profileImageUrl(currentUser.getProfileImageUrl())
                .createdAt(currentUser.getCreatedAt())
                .updatedAt(currentUser.getUpdatedAt())
                .build();
    }


    public Map<String, Object> authenticateAndGenerateToken(AuthDTO authDTO) {
        ProfileEntity user = profileRepository.findByEmail(authDTO.getEmail())
                .orElseThrow(() -> new UsernameNotFoundException("User not found"));
        authenticationManager.authenticate(
                new UsernamePasswordAuthenticationToken(authDTO.getEmail(), authDTO.getPassword())
        );
        String token = jwtUtil.generateToken(user.getEmail(), user.sessionVersion());

        // Build response with token first
        Map<String, Object> response = new LinkedHashMap<>(); // LinkedHashMap preserves insertion order
        response.put("token", token);

        Map<String, Object> userMap = new LinkedHashMap<>(); // LinkedHashMap preserves insertion order
        userMap.put("id", user.getId());
        userMap.put("fullName", user.getFullName());
        userMap.put("email", user.getEmail());
        userMap.put("password", null);
        userMap.put("profileImageUrl", user.getProfileImageUrl());
        userMap.put("createdAt", user.getCreatedAt());
        userMap.put("updatedAt", user.getUpdatedAt());

        response.put("user", userMap);

        return response;
    }
}
