---
name: HDR Console
description: 手写数字识别系统的 PC 管理端——可核对的实验目录
colors:
  ink: "#12203a"
  ink-2: "#3a4b66"
  ink-3: "#5c6c85"
  ink-4: "#8b99ae"
  rail: "#f7faff"
  rail-2: "#e8f0fe"
  ground: "#eef3fa"
  paper: "#ffffff"
  inset: "#f3f7fd"
  rule: "#d9e2f0"
  accent: "#2563eb"
  accent-deep: "#1d4ed8"
  success: "#1f7a5c"
  warning: "#a8701a"
  danger: "#c0392b"
  steel: "#4b6e8c"
typography:
  display:
    fontFamily: "'Segoe UI', 'PingFang SC', 'Microsoft YaHei UI', 'Microsoft YaHei', sans-serif"
    fontSize: "22px"
    fontWeight: 700
    lineHeight: 1.2
    letterSpacing: "-0.01em"
  headline:
    fontFamily: "'Segoe UI', 'PingFang SC', 'Microsoft YaHei UI', 'Microsoft YaHei', sans-serif"
    fontSize: "15px"
    fontWeight: 700
    lineHeight: 1.35
  title:
    fontFamily: "'Segoe UI', 'PingFang SC', 'Microsoft YaHei UI', 'Microsoft YaHei', sans-serif"
    fontSize: "13.5px"
    fontWeight: 700
    lineHeight: 1.4
  body:
    fontFamily: "'Segoe UI', 'PingFang SC', 'Microsoft YaHei UI', 'Microsoft YaHei', sans-serif"
    fontSize: "14px"
    fontWeight: 400
    lineHeight: 1.55
  label:
    fontFamily: "'Cascadia Mono', 'SFMono-Regular', Consolas, monospace"
    fontSize: "9.5px"
    fontWeight: 500
    lineHeight: 1.5
    letterSpacing: "0.11em"
  metric:
    fontFamily: "'Cascadia Mono', 'SFMono-Regular', Consolas, monospace"
    fontSize: "19px"
    fontWeight: 500
    lineHeight: 1.4
rounded:
  hairline: "1px"
  base: "2px"
spacing:
  xs: "4px"
  sm: "8px"
  md: "12px"
  lg: "16px"
  xl: "18px"
  xxl: "22px"
  page: "32px"
components:
  button-primary:
    backgroundColor: "{colors.accent}"
    textColor: "{colors.paper}"
    rounded: "{rounded.base}"
    padding: "0 13px"
    height: "32px"
  button-default:
    backgroundColor: "{colors.paper}"
    textColor: "{colors.ink}"
    rounded: "{rounded.base}"
    padding: "0 13px"
    height: "32px"
  input:
    backgroundColor: "{colors.paper}"
    textColor: "{colors.ink}"
    rounded: "{rounded.base}"
    height: "32px"
  nav-item-active:
    backgroundColor: "{colors.rail-2}"
    textColor: "{colors.accent-deep}"
    rounded: "{rounded.base}"
    height: "34px"
  record-card:
    backgroundColor: "{colors.paper}"
    textColor: "{colors.ink}"
    rounded: "{rounded.base}"
    padding: "16px"
---

# Design System: HDR Console

## Overview

**Creative North Star: "可核对的实验目录"**

这套界面是一本可以当场核对的实验目录，而不是一块展示数据的仪表盘。每条记录——一次训练、一个模型、一个账号——都带着三样东西：左上角一张写着记录类型的纸标签，右上角一枚写着状态的印章，以及随时可查的来源标注。界面用细线把内容分开，用留白代替装饰，用等宽字体把数字摆成可以被逐行读的表格。它假设使用者正在核对自己跑出来的结果，而不是在浏览产品介绍。

颜色克制到只有一种强调色：天青蓝只在「可点击的主动作」和「进行中 / 当前 / 在用」这类时间性状态上出现。其余状态用深绿、赭黄、暗红与文字一起表达，不靠颜色单独传达信息。密度偏紧，但每个数字、每个标签都有固定的位置和字号。

**Key Characteristics:**

- 晨雾灰蓝地面 + 纸白面板 + 云白导轨，三段明度拉开层级。
- 只有一种强调色（天青蓝），只给「当前/进行中」与主动作。
- 一个签名动作：记录卡的纸标签 + 状态印章 + Epoch 格带。
- 等宽字体承担所有字段名、ID、Epoch、指标，正文用系统无衬线。
- 无阴影：深度只来自 1px 细线和背景明度差。

## Colors

冷白基底上的一枚蓝色印章，像在浅蓝档案纸上盖了一枚章。

### Primary

- **天青蓝** (`accent`): 唯一的强调色。用于主按钮、选中导航项、「运行中」印章、当前任务的 Epoch 格带、预测概率的最高项与焦点环。一个屏幕里出现次数通常不超过五处。

### Neutral

- **云白** (`rail`): 左侧导航导轨底色，比纸面略冷一档，用一条细线与内容区分开。
- **纸白** (`paper`): 面板、记录卡、输入框的底。
- **晨雾灰蓝** (`ground`): 页面地面。比纸面深一档，用来分隔面板而不是用阴影。
- **海军墨** (`ink`): 正文、标题与数据曲线的主色。
- **次级墨** (`ink-2`): 表格正文、说明文字。
- **三级墨** (`ink-3`): 字段名、表头、元信息。最低一档仍保持 4.5:1 以上。
- **细线** (`rule`): 所有 1px 分隔线；`inset` 是表头与格带未填充的底。
- **铜青** (`steel`): 图表第三序列与辅助信息。

### Named Rules

**The One Blue Rule.** 天青蓝只做两件事：可点击的主动作，和此刻正在发生的事。它不能用于装饰、分类标签或说明文字；一屏里超过五处就删。

**The Ink-on-Paper Rule.** 文字只用墨色阶，不给文字上色来表达情绪；状态文字除外，且必须同时有文字说明。

## Typography

**Display Font:** Segoe UI / PingFang SC / Microsoft YaHei UI（系统无衬线栈）
**Body Font:** 同上
**Label/Mono Font:** Cascadia Mono / SFMono-Regular / Consolas（等宽）

**Character:** 中文用系统无衬线，保证在 Windows 投影和宿舍屏上都清晰；数字、ID、路径、Epoch 全部切到等宽并启用 tabular numerals，让指标像表格一样能上下对齐。两种字体分工明确：无衬线负责说，等宽负责记。

### Hierarchy

- **Display** (700, 22px, 1.2): 页面标题，每页只出现一次。
- **Headline** (700, 15px, 1.35): 记录卡标题，如一次实验或一个模型的名字。
- **Title** (700, 13.5px, 1.4): 面板标题。
- **Body** (400, 14px, 1.55): 正文与表单；说明性段落限制在 68ch 以内。
- **Label** (500, 9.5px, 0.11em, 全大写): 字段名、表头、记录类型标签。中文标签不用全大写，只保留字距。
- **Metric** (500, 19px, 等宽): 记录卡里的关键数字；表格里的数字统一 12.5px 等宽。

### Named Rules

**The One Title Rule.** 一页只写一次页面标题。顶栏不重复页面名，面包屑只在真的需要层级时出现；页面标题下方最多一句描述。

**The Tabular Rule.** 任何会被纵向比较的数字都走等宽字体与 tabular numerals；比例数字不参与排版对齐。

## Layout

左侧 228px 固定导轨，右侧 56px 顶栏 + 内容区。内容区最大 1360px 居中，左右留 32px。页面结构固定为：页面头（标题 + 一句描述 + 右侧动作，下缘 1px 细线）→ 内容区（18px 纵向节奏）。

一级页面固定七个，导航分成「运行 / 资产 / 管理」三组，组标签是 9.5px 等宽小字。详情不新开页面：模型用右侧抽屉，训练任务用页面内的任务选择器 + 标签页（曲线 / 指标 / 日志 / 配置）。

1180px 以下两栏收成一栏（1080px 断点）；980px 以下导轨收成 64px 图标条；720px 以下导轨变成顶部横向滚动条，内容区单栏。

## Elevation & Depth

**系统不使用投影。** 深度只来自三段背景明度（地面 / 纸面 / 内嵌底）和 1px 细线。抽屉与对话框是唯一例外：它们用带偏移和模糊的投影表示浮层，而不是装饰。

### Shadow Vocabulary

- **overlay** (`0 18px 48px rgba(18,32,58,.14)`): 抽屉、对话框、下拉面板。
- **overlay-light** (`0 10px 28px rgba(18,32,58,.1)`): 下拉菜单与消息提示。

### Named Rules

**The Hairline Rule.** 需要分隔时先试 1px 细线，再试背景差；两者都不够才允许投影，且只用于浮层。

## Shapes

直角为主：卡片与输入是 2px 圆角，标签、印章、Epoch 格带是 1px 甚至 0。没有大圆角、没有胶囊形、没有描边图标底。记录卡的纸标签从卡片上缘垂下，是唯一一处「有方向」的造型。

## Components

### Buttons

- **Shape:** 2px 圆角，32px 高，13px 内边距。
- **Primary:** 天青蓝底、纸白字；承担「启动训练」「识别数字」这类唯一主动作。
- **Hover / Focus:** hover 加深到 `accent-deep`；焦点用天青蓝 2px 外描边，偏移 2px。
- **Secondary:** 纸白底 + 1px 细线 + 墨字；无阴影。危险操作只把文字与描边转暗红，不用大面积红色填充。

### Cards / Containers

- **Corner Style:** 2px。
- **Background:** 纸白；地面为晨雾灰蓝。
- **Border:** 1px 细线，无阴影。
- **Internal Padding:** 面板 16px，记录卡 16px，表格单元 11px/14px。

### Inputs / Fields

- **Style:** 纸白底、1px 细线、2px 圆角、32px 高；数字输入左对齐并占满列宽。
- **Focus:** 边框转天青蓝并加 3px 极淡蓝色光环。
- **Error:** 暗红边框 + 下方 11px 说明；错误文案说清原因和下一步。

### Navigation

- 导轨 228px，云白底 + 右侧 1px 细线；组标签 9.5px 等宽、四级墨；菜单项 34px 高、13px 字、圆角 2px。当前项用 `rail-2` 浅蓝底 + 蓝色文字 + 右侧 5px 天青蓝小方块标记，不用左侧色条。
- 顶栏只放服务状态、同步时间、刷新与账号动作，不重复页面标题。
- 720px 以下变成横向滚动的顶部导航，图标 + 文字不换行，右缘渐隐。

### Record Card (signature)

记录卡是这套系统的签名组件：上缘垂下一张 20px 高的纸标签（全大写等宽，标识记录类型），右上角一枚旋转 -1.5° 的描边印章（运行中 / 在用 / 已完成 / 已取消 / 待提交），正文是一组 dl 字段（等宽字段名 + 值）。训练类记录卡在字段下方加一条 Epoch 格带：每个 epoch 一个小方格，已完成填海军墨、当前填天青蓝、未开始留空。

### Source Marks

「真实数据 / 演示数据」不是彩色标签，而是一枚 9.5px 等宽小标记：真实数据是实心小方块，演示数据是空心小方块并转赭黄。它出现在面板头与页面头，克制但不会被省略。

## Do's and Don'ts

### Do:

- **Do** 每页只写一次标题，标题下最多一句描述。
- **Do** 用 1px 细线分区，用 18px 纵向节奏组织面板。
- **Do** 让数字走等宽字体并对齐；缺失值写「未记录」，不用 0 填充。
- **Do** 用记录卡承载「一次任务 / 一个模型 / 一个账号」，把详情收进抽屉或标签页。
- **Do** 给每个失败状态写清原因和下一步动作。

### Don't:

- **Don't** 用四种颜色的指标卡或彩色顶部边框表达分类。
- **Don't** 在标题上方加小号引导词或 eyebrow；标题自己承担层级。
- **Don't** 给卡片加投影、渐变、玻璃效果或大圆角。
- **Don't** 让天青蓝出现在非状态、非主动作语境（分类标签、装饰、图标底色）。
- **Don't** 在顶栏重复页面标题或叠加面包屑 + h1 + 副标题三层重复。
- **Don't** 把每次训练任务堆成一张长表；监控页永远是「先选任务，再看一个任务」。
