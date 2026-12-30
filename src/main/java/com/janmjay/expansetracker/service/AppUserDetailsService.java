

package com.janmjay.expansetracker.service;

import com.janmjay.expansetracker.entity.ProfileEntity;
import com.janmjay.expansetracker.repository.ProfileRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.stereotype.Service;

import java.util.Collections;

@Service
@RequiredArgsConstructor
public class AppUserDetailsService implements UserDetailsService {

    private final ProfileRepository profileRepository;


    @Override
    public UserDetails loadUserByUsername(String email) throws UsernameNotFoundException {
        return loadProfile(email, null);
    }

    public UserDetails loadProfile(String email, Integer version) {
        ProfileEntity profile = profileRepository.findByEmail(email)
                .orElseThrow(() -> new UsernameNotFoundException("User not found"));
        if (version != null && profile.sessionVersion() != version) {
            throw new org.springframework.security.authentication.BadCredentialsException("Session expired");
        }

        // Check if account is active
        if (!profile.getIsActive()) {
            System.err.println("Account is not active for email: " + email);
            throw new org.springframework.security.authentication.DisabledException("Account is not activated");
        }

        // Return UserDetails object
        return User.builder()
                .username(profile.getEmail())
                .password(profile.getPassword()) // This should be the encoded password from database
                .authorities(Collections.singletonList(new SimpleGrantedAuthority("ROLE_USER")))
                .accountExpired(false)
                .accountLocked(false)
                .credentialsExpired(false)
                .disabled(!profile.getIsActive())
                .build();
    }
}
