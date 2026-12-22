package com.Orka.Filter;

import com.Orka.constant.Constant;
import com.Orka.signin.ApiTokens;
import com.Orka.user.User;
import com.Orka.util.JwtUtil;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.List;

@Slf4j

public class JwtAuthenticationFilter extends OncePerRequestFilter {
    public static final String SIGNED_IN = "SIGNED_IN";
    private final JwtUtil jwtUtil;
    private final ApiTokens apiTokens;

    public JwtAuthenticationFilter(JwtUtil jwtUtil, ApiTokens apiTokens) {
        this.jwtUtil = jwtUtil;
        this.apiTokens = apiTokens;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain filterChain) throws ServletException, IOException {
        String header = request.getHeader("Authorization");
        if (header != null && header.regionMatches(true, 0, "Bearer ", 0, 7)) {
            // A program with a token that no longer works is told so, whatever else it sends.
            apiTokens.owner(header.substring(7).strip()).ifPresent(username -> SecurityContextHolder.getContext().setAuthentication(
                    new UsernamePasswordAuthenticationToken(User.builder().username(username).build(), null, List.of())));
            filterChain.doFilter(request, response);
            return;
        }
        Cookie [] cookies = request.getCookies();

        if(cookies == null){
            filterChain.doFilter(request,response);
            return;
        }
        if ("OPTIONS".equalsIgnoreCase(request.getMethod())) {
            filterChain.doFilter(request, response);
            return;
        }
        String jwt = "";
        for (Cookie cookie : cookies){
            if(cookie.getName().equals(Constant.JWT_COOKIE)){
                try{
                    jwt = cookie.getValue();
                    String username = jwtUtil.getUsername(jwt);
                    String email = jwtUtil.getEmail(jwt);
                    if (username == null || username.isBlank()) {
                        break; // e.g. a sign-up ticket, which identifies nobody
                    }
                    User tempUser = User.builder().email(email).username(username).build();
                    Authentication auth = new UsernamePasswordAuthenticationToken(
                            tempUser,
                            null,
                            // What programs with a token may not do needs this.
                            List.of(new SimpleGrantedAuthority(SIGNED_IN))
                    );
                    SecurityContextHolder.getContext().setAuthentication(auth);
                } catch (Exception e) {
                    log.debug("Ignoring a token that is expired or not ours");
                }
                break;
            }
        }
        filterChain.doFilter(request,response);
    }
}
