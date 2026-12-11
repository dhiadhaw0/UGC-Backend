package com.yougc.dto;

import com.yougc.util.PhoneRules;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record UpdateMeRequest(
        @Size(max = 100) String firstName,
        @Size(max = 100) String lastName,
        @Size(max = 30) @Pattern(regexp = PhoneRules.REGEX, message = PhoneRules.MESSAGE) String phone,
        @Size(max = 500) @Pattern(regexp = "^(https?://.*)?$", message = "must be an http(s) URL") String avatarUrl) {
}
