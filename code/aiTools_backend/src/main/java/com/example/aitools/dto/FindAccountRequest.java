package com.example.aitools.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import lombok.Data;

import java.io.Serializable;

@Data
public class FindAccountRequest implements Serializable {

    @NotBlank(message = "邮箱不能为空")
    @Email(message = "邮箱格式不正确")
    private String email;

    /** 邮箱验证码（type=find-account），验证邮箱归属后才返回账号 */
    @NotBlank(message = "验证码不能为空")
    private String code;
}
