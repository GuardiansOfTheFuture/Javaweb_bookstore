package com.bookstore.controller;

import com.bookstore.common.ApiResponse;
import com.bookstore.config.AuthContext;
import com.bookstore.config.RequireAuth;
import com.bookstore.dto.AddressDto;
import com.bookstore.dto.AddressRequests.AddressRequest;
import com.bookstore.service.AddressService;
import java.util.List;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 收货地址簿接口：类级 @RequireAuth 覆盖全部 handler，目标用户只从登录会话 AuthContext 取；
 * 请求体里的 AddressRequest 没有 userId 字段且忽略未知字段，伪造 userId 一律无效。
 * 他人地址 / 不存在的 id 由 AddressService.requireOwn 统一返回 404 人话提示。
 */
@RestController
@RequestMapping("/api/addresses")
@RequireAuth
public class AddressController {
    private final AddressService addressService;

    public AddressController(AddressService addressService) {
        this.addressService = addressService;
    }

    @GetMapping
    public ApiResponse<List<AddressDto>> list() {
        return ApiResponse.ok(addressService.list(AuthContext.require().userId()));
    }

    @PostMapping
    public ApiResponse<AddressDto> create(@RequestBody(required = false) AddressRequest request) {
        return ApiResponse.ok("收货地址已添加",
                addressService.add(AuthContext.require().userId(), request));
    }

    @PutMapping("/{id}")
    public ApiResponse<AddressDto> update(@PathVariable String id,
                                         @RequestBody(required = false) AddressRequest request) {
        return ApiResponse.ok("收货地址已保存",
                addressService.update(AuthContext.require().userId(), id, request));
    }

    @DeleteMapping("/{id}")
    public ApiResponse<Void> delete(@PathVariable String id) {
        addressService.delete(AuthContext.require().userId(), id);
        return ApiResponse.ok("收货地址已删除", null);
    }

    @PostMapping("/{id}/default")
    public ApiResponse<AddressDto> setDefault(@PathVariable String id) {
        return ApiResponse.ok("已设为默认地址",
                addressService.setDefault(AuthContext.require().userId(), id));
    }
}
