package com.Orka.controller;

import com.Orka.repository.UserRepository;
import org.springframework.data.domain.Limit;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/** Finds people to give tasks to. Only their usernames: an email address is nobody else's business. */
@RestController
@RequestMapping("/api/users")
public class UsersController {
    private static final int SHOWN = 8;
    private final UserRepository users;

    public UsersController(UserRepository users) {
        this.users = users;
    }

    @GetMapping
    public Map<String, List<String>> search(@RequestParam(defaultValue = "") String q) {
        return Map.of("usernames", q.isBlank() ? List.of() : users.findUsernames(q.strip().toLowerCase(), Limit.of(SHOWN)));
    }

    /** @return those of the names that nobody has */
    @GetMapping("/unknown")
    public Map<String, List<String>> unknown(@RequestParam List<String> names) {
        List<String> asked = names.stream().distinct().limit(200).toList();
        List<String> known = users.findExisting(asked);
        return Map.of("usernames", asked.stream().filter(name -> !known.contains(name)).toList());
    }
}
