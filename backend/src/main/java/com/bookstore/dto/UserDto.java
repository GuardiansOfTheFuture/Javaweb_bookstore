package com.bookstore.dto;

import com.bookstore.domain.UserEntity;

/** Never carries the password hash. */
public record UserDto(
        String id, String username, String phone,
        String cellphone, String email, String address, boolean admin
) {
    public static UserDto from(UserEntity e, boolean admin) {
        return new UserDto(e.getId(), e.getUsername(), e.getPhone(),
                e.getCellphone(), e.getEmail(), e.getAddress(), admin);
    }
}
