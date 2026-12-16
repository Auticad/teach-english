package io.github.auticad.teachenglish.usage;

import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Min;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class UsageController {

    public record Limits(@Min(0) int maxCalls, @DecimalMin("0") double maxCostUsd) {
    }

    private final UsageService usage;

    public UsageController(UsageService usage) {
        this.usage = usage;
    }

    @GetMapping("/api/usage/today")
    UsageService.Today today() {
        return usage.today();
    }

    @PutMapping("/api/admin/limits")
    UsageService.Today saveLimits(@Valid @RequestBody Limits limits) {
        usage.saveLimits(limits.maxCalls(), limits.maxCostUsd());
        return usage.today();
    }
}
