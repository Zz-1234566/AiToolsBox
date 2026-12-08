package com.example.aitools.controller;

import com.example.aitools.common.Result;
import com.example.aitools.service.doc.DocStyle;
import com.example.aitools.service.doc.DocStylePresets;
import com.example.aitools.utils.AuthUtil;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** 内置正式文档样式：前端预览、选择时使用。 */
@RestController
@RequestMapping("/api/doc-style")
@RequiredArgsConstructor
public class DocStyleController {

    private final AuthUtil authUtil;

    @GetMapping("/list")
    public Result<List<DocStyle>> list(HttpServletRequest request) {
        authUtil.getUserIdFromRequest(request);
        return Result.success(DocStylePresets.all());
    }
}
