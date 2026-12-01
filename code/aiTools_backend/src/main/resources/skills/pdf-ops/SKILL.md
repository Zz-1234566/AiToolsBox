---
name: pdf-ops
title: PDF 处理
icon: icon.svg
version: 0.1.0
when: 用户要「合并 PDF / 拆分 / 提取某几页 / PDF 转图片」
tools: [pdf-merge, pdf-split, pdf-to-image]
outputs: [pdf, png]
---

# PDF 处理

## 流程

### 合并
```
pdf-merge(file=file_1, files=[file_2, file_3]) → 一个 pdf
```
`file` 是主文件（必填），其余放 `files`。只传 `files` 时取第一个当主文件；少于两份会报错。
确认顺序：用户没说就按上传顺序，并在回复里说明。

### 拆分
```
pdf-split(file=file_1)                    → 每一页一个 pdf，打包成 zip
pdf-split(file=file_1, ranges="1-3,8")    → 每段一个 pdf，打包成 zip
```
用户说「每一页拆开」时**不要**自己编 ranges，直接不传 ranges。

### 提取页面
```
pdf-split(file=file_1, ranges="2") → zip 里只有第 2 页
```

### 转图片
```
pdf-to-image(file=file_1, pages="1-3")  → 指定页各一张 png，作为文件卡返回
pdf-to-image(file=file_1)               → 全部页
```
```

## 校验
- 页数对不对（合并后 = 各文件页数之和）
- 拆分后总页数守恒
- 转图片张数 = 页数
