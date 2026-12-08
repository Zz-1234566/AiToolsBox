---
name: pdf-edit
title: PDF 转 Word 编辑后导出
icon: icon.svg
version: 0.1.0
when: 用户上传 PDF 并要求修改、填写、替换内容，或要求「PDF 转 Word 改完再转回 PDF」
tools: [file-convert, doc-outline, doc-edit]
outputs: [pdf, docx]
---

# PDF 转 Word 编辑后导出

## 适用判断
- 用户上传 PDF，要求「改一下 / 填一下 / 替换某段 / 删掉某段」→ 用本技能
- 用户只要求「PDF 转 Word」或「PDF 转 TXT」、不需要编辑 → 直接用 `file-convert`
- 用户上传的是 DOCX，要求改完导出 PDF → 跳过第 1 步，从第 2 步开始

## 参数（照抄，别自己改名）
| 工具 | 参数 | 说明 |
|---|---|---|
| `file-convert` | `file`，`targetFormat` | 格式转换；目标格式如 `docx` / `pdf` |
| `doc-outline` | `file` | 查看 docx 的段落编号；改之前必须先看 |
| `doc-edit` | `file`，`edits` / `deleteFrom` / `deleteTo` / `cleanupPageNumbers` | 改文字、删段落范围、清页码 |

## 流程

### 第 1 步：PDF → DOCX
调用：

```json
{"file":"file_1","targetFormat":"docx","hideFile":true}
```

工具返回里会有一行：

```text
[输出文件引用] out_1 = 原文件名.docx（后续工具需要这个文件时，file 参数传 out_1）
```

**后续步骤用 `out_1` 这个引用，不要把 out_1 当成用户附件。**
第一次转换和 doc-edit 都是中间产物，必须传 `hideFile:true`，否则前端会堆出多个下载卡；只有最后转回 PDF 的那次不传 `hideFile`。

### 第 2 步：查看结构
调用：

```json
{"file":"out_1"}
```

工具名是 `doc-outline`。拿到段落序号后再改，不要凭猜测写 index。

### 第 3 步：修改 / 删除整段
改文字：

```json
{"file":"out_1","edits":[{"index":3,"text":"姓名：张三"}],"hideFile":true}
```

删除连续段落（含范围内的表格和分页符）：

```json
{"file":"out_1","deleteFrom":289,"deleteTo":385,"cleanupPageNumbers":true,"hideFile":true}
```

`deleteFrom` / `deleteTo` 用 outline 的 p 序号，且都包含在删除范围内。
`cleanupPageNumbers=true` 会移除正文里的旧页码并把页脚改成自动 `PAGE/NUMPAGES`。
删除整节时优先用删除范围，不要逐段替换成空字符串。

工具会返回新的文件引用，例如：

```text
[输出文件引用] out_2 = 原文件名-已修改.docx
```

### 第 4 步：DOCX → PDF
调用：

```json
{"file":"out_2","targetFormat":"pdf"}
```

工具会返回最终 PDF 的文件卡。

### 第 5 步：回答
- 告诉用户最终 PDF 已生成，可直接下载
- 不要贴文件链接
- 如果中间改了段落，列出改动了哪些 p 序号；如果删除了范围，列出删除了 pX-pY
- 如果 `doc-edit` 回读和预期不一致，照实说哪一段没改成

## 限制
- `doc-edit` 只支持按正文段落序号替换文本，不修改表格单元格、页眉页脚、图片
- 用户要求改表格时，先用 `doc-outline` 说明表格结构，再请用户确认具体单元格
- `file-convert` 只支持已登记的高频格式；转换服务不可用时如实报告「转换服务不可用」
- 最终产物通常是 PDF；如果用户要求保留可编辑的 Word，也把 `out_2` 的文件卡保留给用户
