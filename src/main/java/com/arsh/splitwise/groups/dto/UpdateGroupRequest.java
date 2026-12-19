package com.arsh.splitwise.groups.dto;

import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Size;
import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
public class UpdateGroupRequest {
    @Size(max = 255)
    private String name;

    @Size(max = 255)
    private String description;

    @AssertTrue(message = "Provide a nonblank name or a description")
    public boolean isValidUpdate() {
        return name == null ? description != null : !name.isBlank();
    }
}
