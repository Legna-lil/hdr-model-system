---
name: HDR Console
description: 手写数字识别系统的 PC 管理端——可核对的实验目录
colors:
  ink: "#142443"
  ink-2: "#34445e"
  ink-3: "#50637e"
  ink-4: "#687a95"
  rail: "#f9fbff"
  rail-2: "#e7efff"
  ground: "#f2f5fb"
  paper: "#ffffff"
  inset: "#f5f8fd"
  rule: "#dce5f2"
  rule-strong: "#c5d3e8"
  accent: "#315fd9"
  accent-deep: "#244bb6"
  accent-soft: "#eaf0ff"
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
    fontSize: "17px"
    fontWeight: 700
    lineHeight: 1.35
  title:
    fontFamily: "'Segoe UI', 'PingFang SC', 'Microsoft YaHei UI', 'Microsoft YaHei', sans-serif"
    fontSize: "15px"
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
  control: "8px"
  card: "16px"
  pill: "999px"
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
    rounded: "{rounded.control}"
    padding: "0 13px"
    height: "32px"
  button-default:
    backgroundColor: "{colors.paper}"
    textColor: "{colors.ink}"
    rounded: "{rounded.control}"
    padding: "0 13px"
    height: "32px"
  input:
    backgroundColor: "{colors.paper}"
    textColor: "{colors.ink}"
    rounded: "{rounded.control}"
    height: "32px"
  nav-item-active:
    backgroundColor: "{colors.rail-2}"
    textColor: "{colors.accent-deep}"
    rounded: "{rounded.control}"
    height: "34px"
  record-card:
    backgroundColor: "{colors.paper}"
    textColor: "{colors.ink}"
    rounded: "{rounded.card}"
    padding: "18px"
  page-tile:
    backgroundColor: "{colors.paper}"
    textColor: "{colors.ink}"
    rounded: "{rounded.card}"
    padding: "16px 18px"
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
- 页面标题只出现在顶栏面包屑里；卡片用 1px 细线 + 极淡投影分层。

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

- **Display** (700, 22px, 1.2): 概览主视觉与空状态里的强调标题；普通页面不再另起大标题。
- **Headline** (700, 17px, 1.35): 记录卡标题，如一次实验、一个模型的名字。
- **Title** (700, 15px, 1.4): 面板标题与图表标题。
- **Body** (400, 14px, 1.55): 正文与表单；说明性段落限制在 68ch 以内。
- **Label** (500, 9.5px, 0.11em, 全大写): 字段名、表头、记录类型标签。中文标签不用全大写，只保留字距。
- **Metric** (500, 19px, 等宽): 记录卡里的关键数字；表格里的数字统一 12.5px 等宽；统计口径磁贴的数字 30px。

### Named Rules

**The Breadcrumb Title Rule.** 页面标题只写在顶栏面包屑的当前项里，正文不再重复标题与描述；页面说明放进面包屑右侧「?」的帮助浮层。

**The Tabular Rule.** 任何会被纵向比较的数字都走等宽字体与 tabular numerals；比例数字不参与排版对齐。

## Layout

左侧 228px 固定导轨，右侧 62px 顶栏 + 内容区。内容区最大 1480px 居中，左右留 32px。页面不再有标题区：顶栏面包屑（分组 / 页面 / 「?」）承担标题，正文直接从工具栏或内容开始，纵向节奏 18px。

一级页面固定七个，导航分成「运行 / 模型 / 管理」三组，组标签是 9.5px 等宽小字。详情不新开页面：模型用右侧抽屉，训练任务用页面内的任务选择器 + 标签页（曲线 / 指标 / 日志 / 配置）。

1080px 以下两栏收成一栏；980px 以下导轨收成图标条；720px 以下导轨变成顶部横向滚动条，内容区单栏，工具栏左对齐。

## Elevation & Depth

**卡片用一层极淡投影 + 1px 细线离开地面，不做悬浮表演。** 投影只有两级：卡片（`0 2px 3px #233c6610, 0 10px 24px #233c6605`）与浮层（带偏移和模糊，用于抽屉、对话框、下拉）。卡片 hover 时最多上移 1px，不放大阴影。

### Shadow Vocabulary

- **card** (`0 2px 3px #233c6610, 0 10px 24px #233c6605`): 面板、记录卡、统计磁贴。
- **overlay** (`0 18px 48px rgba(18,32,58,.14)`): 抽屉、对话框、下拉面板。
- **overlay-light** (`0 10px 28px rgba(18,32,58,.1)`): 下拉菜单与消息提示。

### Named Rules

**The Hairline Rule.** 需要分隔时先试 1px 细线，再试背景差；投影只用来表示「这一层浮在地面之上」。

## Shapes

卡片 16px 圆角，控件 8px，标签与印章仍是 1px 直角，统计磁贴与面板同圆角。没有悬浮药丸、没有描边图标底。记录卡的纸标签从卡片上缘垂下，是唯一一处「有方向」的造型。

## Components

### Buttons

- **Shape:** 8px 圆角，32px 高，13px 内边距。
- **Primary:** 天青蓝底、纸白字；承担「启动训练」「识别数字」这类唯一主动作。
- **Hover / Focus:** hover 加深到 `accent-deep`；焦点用天青蓝 2px 外描边，偏移 2px。
- **Secondary:** 纸白底 + 1px 细线 + 墨字；无阴影。危险操作只把文字与描边转暗红，不用大面积红色填充。可切换的工具按钮（如橡皮擦）激活时用浅蓝底 + 蓝边 + 蓝字。

### Cards / Containers

- **Corner Style:** 16px。
- **Background:** 纸白；地面为晨雾灰蓝。
- **Border:** 1px 细线 + card 投影。
- **Internal Padding:** 面板 18px，记录卡 18px，表格单元 11px / 14px。

### Inputs / Fields

- **Style:** 纸白底、1px 细线、8px 圆角、32px 高；数字输入左对齐并占满列宽。
- **Focus:** 边框转天青蓝并加 3px 极淡蓝色光环。
- **Error:** 暗红边框 + 下方 11px 说明；错误文案说清原因和下一步。

### Navigation

- 导轨 228px，云白底 + 右侧 1px 细线；组标签 9.5px 等宽、四级墨；菜单项 34px 高、13px 字、8px 圆角。当前项用 `rail-2` 浅蓝底 + 蓝色文字 + 右侧 5px 天青蓝小方块标记，不用左侧色条。普通用户看不到「用户管理」。
- 顶栏左侧是面包屑：`分组 / 页面 / ?`，分组可点回该组第一个页面；「?」打开本页功能说明浮层（一句描述 + 2–3 条要点）。顶栏右侧只放服务状态、刷新与账号动作。
- 720px 以下面包屑只保留当前页面 + 「?」，导航变成横向滚动的顶部条。

### Record Card (signature)

记录卡是这套系统的签名组件：上缘垂下一张 20px 高的纸标签（全大写等宽，标识记录类型），右上角一枚旋转 -1.5° 的描边印章（运行中 / 在用 / 已完成 / 已取消 / 待提交），正文是一组 dl 字段（等宽字段名 + 值）。训练类记录卡在字段下方加一条 Epoch 格带：每个 epoch 一个小方格，已完成填海军墨、当前填天青蓝、未开始留空。

### Source Marks

「真实数据 / 演示数据」不是彩色标签，而是一枚 9.5px 等宽小标记：真实数据是实心小方块，演示数据是空心小方块并转赭黄。它出现在面板头与工具栏，克制但不会被省略。

## Do's and Don'ts

### Do:

- **Do** 让顶栏面包屑承担页面标题，正文不再重复标题与描述；页面说明放进「?」浮层。
- **Do** 页面级操作（搜索、筛选、刷新、切范围、选任务）放进顶部 `.page-toolbar`，左说明、右操作。
- **Do** 用 1px 细线分区，用 18px 纵向节奏组织面板。
- **Do** 让数字走等宽字体并对齐；缺失值写「未记录」，不用 0 填充。
- **Do** 用记录卡承载「一次任务 / 一个模型 / 一个账号」，把详情收进抽屉或标签页。
- **Do** 多步任务用分段进度条 + 单步校验；统计页用口径磁贴切换图表。
- **Do** 给每个失败状态写清原因和下一步动作。

### Don't:

- **Don't** 用四种颜色的指标卡或彩色顶部边框表达分类。
- **Don't** 在正文里再写一遍面包屑已经给出的页面标题，或叠加面包屑 + h1 + 副标题三层重复。
- **Don't** 给卡片叠多层投影、渐变、玻璃效果或超过 16px 的圆角。
- **Don't** 让天青蓝出现在非状态、非主动作语境（分类标签、装饰、图标底色）。
- **Don't** 把每次训练任务堆成一张长表；监控页永远是「先选任务，再看一个任务」。
- **Don't** 把统计口径解释塞回页面顶部；它们属于「?」浮层和每个口径磁贴的一句说明。

## Design Methods

2026-11-22 起，这套界面用五种固定方法组织页面。新页面优先复用它们，而不是重新发明标题区和布局。

### 1. 面包屑即标题 (Breadcrumb as the page title)

- 顶栏左侧固定为 `分组 / 页面`，分组是回到该组第一个页面的链接；页面名后紧跟一枚 22px 的「?」按钮。
- 页面功能说明、统计口径、输入限制写进「?」浮层：一句描述 + 2–3 条要点。正文不再重复标题与说明。
- 正文的第一块是工具栏或内容本身。不要为了「有个标题」再开一个标题区。
- 效果：每页省下 60–90px 垂直空间，标题永远在同一位置，页面之间切换时不会跳动。

### 2. 工具栏优先 (Toolbar-first page)

- 页面级操作（搜索、筛选、刷新、切范围、选任务）排成一行：`.page-toolbar`，左侧 `.toolbar-note` 说明，右侧操作。
- 操作多时允许换行；窄屏左对齐。操作不进入正文第一个面板头，也不随内容滚动。
- 页面正文里只保留与「这一块数据」有关的局部操作（例如历史表内的筛选）。

### 3. 分段进度条向导 (Step wizard)

- 适用：需要按顺序填写、中途可回看、提交后不可改的任务（模型训练）。
- 顶部 4 段进度条：每段一个步骤名 + 状态词（已完成 / 进行中 / 待设置）；已完成的步骤可点击回退，未到的不可跳。
- 一次只显示一步的内容，单栏最大 1040px；底部固定「上一步」与「下一步 / 启动训练」。
- 每步用 `validateField` 单独校验，最后一步复核全部并展示只读摘要；提交成功后直接跳到结果页（训练监控）。
- 不为 3 个以内字段的简单表单使用向导；向导也不允许所有步骤同时展开。

### 4. 口径磁贴 (Portfolio tiles)

- 适用：同一份数据有多个观察角度的页面（统计分析）。
- 顶部一排磁贴：序号 + 图标 + 名称 + 关键数字 + 一句口径说明；选中项蓝边、浅蓝底、深一号字重。
- 下方只显示当前口径的一个面板（图表或表格）；切换磁贴即切换面板，不堆叠多个图表，也不整页滚动。
- 磁贴是真正的按钮（`role="tab"` + `aria-selected`），键盘可达；移动端两列，360px 以下单列。

### 5. 同源笔刷 (One brush, two tools)

- 画布类工具把「画笔 / 橡皮擦」实现为同一支笔的两种状态：只改 `strokeStyle` 与 `lineWidth`，不引入第二套绘制逻辑。
- 橡皮擦用画布背景色覆盖，宽度约为画笔的 2.2 倍；激活时按钮变浅蓝底 + 蓝边 + 蓝字，光标改为 cell。
- 擦除即视为重新输入：清空旧结果、取消进行中的请求；与「清空画布」的区别只是擦除是局部的。

### Named Rules

**The Toolbar Rule.** 页面级操作永远在内容之前、一行以内；正文第一块不承担页面动作。

**The One Step Rule.** 向导一次只问一件事，当前步必须能单独校验通过才允许前进。

**The One Lens Rule.** 统计页同一时刻只展示一个口径；切换不滚动、不叠加。

**The Beijing Time Rule.** 后端时间一律按 UTC/带偏移的 ISO 返回，界面统一用 `formatBeijingTime()` 显示为 `YYYY-MM-DD HH:mm:ss`（Asia/Shanghai）；不要直接渲染原始 ISO 字符串，纯日期字段保持原样。

**The Searchable Select Rule.** 选项可能增长的 `<el-select>` 一律使用 `LazySelect`：首屏 5 条 + 底部「加载更多（剩余 N 条）」，每次追加 5 条；搜索时在**全量**选项中匹配并展示全部结果（底部提示「在全部 N 条中搜索」）。固定 2–5 个枚举的下拉保持普通 `el-select`，不加搜索框与分页。
