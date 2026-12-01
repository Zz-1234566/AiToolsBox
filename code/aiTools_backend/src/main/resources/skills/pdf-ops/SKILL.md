---
name: pdf-ops
title: PDF 处理
icon: icon.svg
version: 0.1.1
when: 用户要「合并 PDF / 拆分 / 提取某几页 / PDF 转图片」
tools: [pdf-merge, pdf-split, pdf-to-image]
outputs: [zip, png]
---

# PDF 处理


## 参数（照抄，别自己改名）
| 工具 | 参数 | 说明 |
|---|---|---|
| `pdf-merge` | `file`，`files=[file_2,…]` | 少于 2 份直接报错 |
| `pdf-split` | `file`，`ranges`（可省） | 不传 ranges = 每页一个；产物是 zip |
| `pdf-to-image` | `file`，`pages`（可省） | 不传 = 全部页；产物是 png |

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

## 定位不确定就先反问
- 表里出现合并单元格、表头对不上、同名列有多份 → 先说你看到的实际结构，再问一句"要改的是哪一行/哪一列"
- 用户说的"第 N 页 / 第一行"和文件实际结构不符（比如第 2 行是合并的说明行）→ 报实情，让他确认，不要自己挑一个填
- 多个同名段落、多个同名文件 → 列出候选编号让他选

## 校验
- 合并：工具回报「合并了 N 份，结果 M 页」，M 必须等于各份页数之和
- 拆分：工具回报「原文件 X 页，打包出 Y 个 PDF」——**产物是一个 zip**，
  告诉用户"zip 里有 Y 个 PDF"，不要说"给你 Y 个 PDF 文件"
- 转图片：工具会逐页推图片卡，张数必须等于该页段页数

## 失败处理（照实说）
- 工具报错就是没做成：把错误原文的关键信息告诉用户，**不要**改写成"已完成"
- 最多重试 1 次（换个参数再来）；再失败就停下来问用户，别继续换着猜
- 工具返回的"回读校验"才是事实；回读和预期不符，照回读说
