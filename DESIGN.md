---
version: alpha
name: Zhijian-Bookstore-design
description: 纸间书店设计规范。淘宝京东电商结构（商品流密度、三栏详情、价格层级）+ 冷灰骨架+墨黑主色（浩哥定版：不要红色配色）+ 液态玻璃（控制中心式大圆角磨砂）与纸间双页 Logo。参照 Apple 留白层级、Stripe/Linear 克制组件（经 VoltAgent/awesome-design-md 第三方分析借鉴结构与数值逻辑，不照抄品牌资产），密度分区：门面疏、交易密。
colors:
  primary: "#151618"
  primary-hover: "#3C5A6B"
  primary-soft: "#E8EEF2"
  preview: "#0E7C86"
  preview-soft: "#E6F5F6"
  ink: "#1F2329"
  ink-secondary: "#3C4449"
  ink-muted: "#646A73"
  canvas: "#F5F6F8"
  surface: "#FFFFFF"
  surface-soft: "#F3F4F6"
  hairline: "#E5E7EB"
  hairline-soft: "#EEF0F2"
  logo-stroke: "#232A31"
  logo-inner: "#7FA3B5"
typography:
  display: { fontSize: 28px, fontWeight: 600, lineHeight: 1.2, letterSpacing: -0.02em }
  section-title: { fontSize: 20px, fontWeight: 600, lineHeight: 1.3, letterSpacing: -0.01em }
  page-title: { fontSize: 20px, fontWeight: 600, lineHeight: 1.3 }
  body: { fontSize: 14px, fontWeight: 400, lineHeight: 1.6 }
  book-title: { fontSize: 14px, fontWeight: 500, lineHeight: 1.45 }
  caption: { fontSize: 12px, fontWeight: 400, lineHeight: 1.5 }
  price: { fontSize: 22px, fontWeight: 700, lineHeight: 1, fontFeature: tnum }
  metric: { fontSize: 24px, fontWeight: 600, lineHeight: 1.1, fontFeature: tnum }
rounded:
  xs: 4px
  sm: 6px
  md: 8px
  lg: 12px
  xl: 16px
  pill: 999px
spacing:
  xs: 4px
  sm: 8px
  md: 12px
  lg: 16px
  xl: 24px
  section: 40px
  section-lg: 48px
components:
  button-primary: { backgroundColor: "{colors.primary}", textColor: "#FFFFFF", rounded: "{rounded.md}", padding: 10px 20px }
  button-ghost: { backgroundColor: "{colors.surface}", textColor: "{colors.ink}", rounded: "{rounded.md}", padding: 10px 20px }
  input: { backgroundColor: "{colors.surface}", rounded: "{rounded.md}", padding: 12px 16px }
  product-card: { backgroundColor: "{colors.surface}", rounded: "{rounded.lg}", padding: 12px }
  filter-chip: { rounded: "{rounded.sm}", padding: 4px 10px }
---

# 纸间书店 DESIGN.md

开发前先读本文件。AGENTS.md 管怎么建，本文件管长什么样。每次被浩哥纠正的设计点写回这里。

## Overview

纸间书店是电商站，不是落地页：商店负责卖货，后台负责干活。首屏 3 秒说清这是什么书店、主打什么、下一步点哪；文案大白话，不编造销量/评价/库存/促销/支付运费退换规则，缺真实数据就留空或明示状态。

视觉定调：冷灰骨架（画布 `#F5F6F8`、白卡、墨色 `#1F2329`）+ 墨黑主色/钢蓝灰强调 + 试读冷青蓝；**不要红色配色（浩哥 2026-12-29 定版）**。参照 Apple 的留白层级与单强调色纪律、Stripe 的克制组件与等宽数字、Linear 的表面阶梯与 8px 圆角（借鉴来源 VoltAgent/awesome-design-md 第三方分析，只借结构与数值逻辑，不照抄品牌资产/字体/商标）。密度分区：门面层（轮播/专题）疏，交易层（商品流/详情购买区/后台）密——信息量靠网格与字阶分层，不靠缩小字号和加框。

浩哥去 AI 味三条（最高优先）：
1. 删死板分割线和乱框，间距留白拉大——区块靠留白与底色交替分区，不靠 1px 边框+圆角+阴影。
2. 砍满屏杂乱小字和红绿大标签，只留核心大数字——价格/评分/指标放大，次要信息纯文字或删，同一信息不重复标注。
3. 侧边栏折叠分组，卡片对齐收紧不挤——后台左侧栏分组可折叠，列表紧凑行整表一容器。

## Colors

- **主色墨黑**：`#151618` 做价格大数字、主 CTA（胶囊）、选中下划线；强调钢蓝灰 `#3C5A6B` 只 hover/点缀。**全站禁用红色配色**（含价格/标签/角标/选中）；错误提示不用红——深灰玻璃胶囊+文案语义。分类/库存/评分冷灰文字，不满屏彩色标签。
- 试读冷青蓝 `#0E7C86` 只用于试读入口，与购买动作区分。
- 表面阶梯（Linear 光面版）：画布冷灰 → 卡片白 → 悬停/选中深一阶，配 1px hairline `#E5E7EB`；层级靠明度差，不靠阴影堆料。
- 深色模式：画布 `#14161A`、面板 `#1E2127`、hairline `#373C44`；价格反白 `#EEF0F3`、主 CTA 反白墨字保对比，正文对比度 ≥4.5:1，不灰上加灰。
- 组件不写裸 hex，用语义 token（`--brand`/`--on-brand`/`--ink`/`--line` 等 CSS 变量）。

## Typography

- 字阶拉开：价格 22px/700 等宽数字（tabular-nums）是商品卡主角；书名 14px/500 两行截断；作者/分类/库存 12px 冷灰；10–11px 只留页脚法务，不进商品卡。
- 页面标题 20px/600 无衬线；衬线（font-display）只留 Logo、书名展示、价格大数字。禁英文 eyebrow 眉题+大标题+说明小字三件套，禁标题单字上色、全大写标签。
- 评价均分、后台指标用大数字（24px+）撑场面，标签 12px。

## Layout

- 容器 1200–1280px；商品网格桌面 5–6 列、gutter 12–16px、卡内 padding 12px；移动双列。
- Section 间距 40–48px，标题下 16px；门面层标题上方留足空气，交易层收紧。
- 详情三栏（封面/购买区/同类推荐）gap 24px 用留白代替框线，只保留购买区一张卡；下吸顶 Tab。
- 价格与条款放一起，控件与结果放一起；筛选即时反馈，筛选签选中只墨黑字+墨黑下划线。

## Elevation & Depth

- 卡片默认无阴影（Apple 纪律：唯一阴影给产品图——书封一道柔影）；hover 只边框变钢蓝灰，不上浮弹跳。
- **流动纹理渐变（浩哥 2026-12-30 参考图定版）**：冷蓝青+墨黑+钢蓝的缓慢流动大面（CSS 动画渐变网格（大色团 blur 84 融合）+ 双丝绸亮带弯折（高光脊）+ 深邃暗角 + SVG turbulence 细颗粒噪点 + 斜向柔光带，24–32s 缓慢漂移弯折，`prefers-reduced-motion` 静止），玻璃卡浮于其上、大圆角 28px、黑胶囊按钮。**例外边界**：流动只做大胆面两处——首页轮播背景（封面同图模糊低透明度 luminosity 融入保书的身份）与认证面（登录/注册同属一面，2026-12-30 注册并入，AuthShell 共用外壳）；其余页面克制，不铺流动底。**不用红、不用紫**（与不要红色、禁紫渐变定版不冲突：流动色域锁冷蓝青区间，变体 hue-rotate ±16° 内）。组件 `FlowGradient.vue`，无 canvas/第三方库。
- **液态玻璃（浩哥参考手机控制中心定版）**：关键面用大圆角（面板 28px/胶囊 999px/圆形按钮）+ 半透明磨砂透出背景色彩 + backdrop blur 18–22px saturate 165% + 1px 亮边 + 内高光/柔和内发光 + 柔阴影。适用：导航、搜索胶囊、轮播文案卡/箭头、认证表单（登录/注册）、试读抽屉、后台侧栏分组、聊天窗、toast 胶囊、圆形图标按钮。守 anti-slop：不玻璃套娃、不满屏卡、文字可读优先，backdrop 不支持回退实底（`@supports`）。
- 后台深度靠表面阶梯+hairline，拒绝投影堆料。

## Shapes

圆角阶梯：标签/徽章 4–6px、按钮与输入框统一 8px、商品卡 12px、轮播大容器 16px、pill 只给筛选 chip/状态/轮播指示。书封圆角 4–6px（书是方物）。禁满屏 rounded-2xl、卡套卡、胶囊泛滥。

## Components

- 商品卡：封面（可试读徽标只出现一次）→ 书名 → 评分（无评价不渲染占位）→ 分类纯文字 → 价格大数字+库存纯文字 → 加购按钮。
- 轮播：玻璃只留文案卡一层、箭头正圆贴边垂直居中；流动面必须被真实内容填充（浩哥 2026-12-30「太空了」）——简介+库存+价格、右侧书架条叠排真实封面、底部信息带（接口真数统计/分类入口/试读与 AI 入口，纯文字不套卡）、热门搜索词进文案卡；无真实数据整项隐藏，不编造填充。
- 后台：≥1024px 左侧栏 208px 可折叠 56px，分组商品/交易/内容/系统，选中冷灰蓝浅底胶囊+左侧 2px 墨线；订单紧凑行、金额右对齐成列；概览指标带无卡框。移动端横向签。
- 表单标签永远可见，错误贴字段；触控 ≥44px；focus ring 不删；假表单零容忍。
- **认证面（登录/注册，2026-12-30 定版）**：分屏左品牌故事（真实功能点+真实书封小条填充，无数据整条隐藏）右液态玻璃表单，玻璃卡内钉浅色令牌（深色模式仍是色带上的白卡）；输入 48px 实底微透、持久标签在字段上方（placeholder 只作示例）、focus 钢蓝 2px ring+标签变色；错误贴字段（aria-describedby/aria-invalid，不用红：深灰字+钢蓝左边线）、提交后聚焦首错、登录失败保留用户名只清密码；密码显隐切换；主按钮黑胶囊、空表单弱化但可点校验、loading spinner 防重复且不移位；注册分「账号/联系与收货」两组留白分区不套卡；autocomplete 齐全（username/current-password/new-password/tel/email/street-address）；移动单列（品牌区收紧、功能点与书封条桌面才展开）；无自助找回密码不做假链接，明示联系店主。

## Do's and Don'ts

Do：真实书封当主视觉；底色交替分区；大胆只花一处（首页轮播），Operate 页克制；功能状态齐全（加载/空/错误/缺货）；动效 ease-out、退出更快、reduced-motion 直达。
Don't：紫色/紫蓝渐变、超大标题、悬浮发光球、玻璃套娃、英文眉题、信任四宫格/服务卡自证、编造促销销量、暖奶油+衬线+陶土文艺脸、emoji 当图标、每段 fade-up。流动渐变是受控例外（见 Elevation 流动纹理渐变条）：只轮播+认证面（登录/注册）两处、冷蓝青不红不紫，扩散到交易/后台页即违规。

## Responsive Behavior

桌面/移动截图双验，重要页多宽度查裁切重叠；移动详情底部固定栏「试读｜加购｜立即购买」；横向滚动只允许类目行/表格容器。

## Iteration Guide

每轮改 UI：Pinterest 先找灵感 → 读本文件 → 改 → 桌面/移动截图 → 独立审查 5 处 AI 痕迹（概念>结构>视觉）→ 修改前后对比 → 纠正点写回本文件。流程封装在 custom skill `anti-slop-design`。

## Known Gaps

生产 MySQL 直连未真跑；真机触摸与 backdrop-filter 回退未实机验证；支付/运费/退换规则待浩哥定版，文案不编造；AI 真实 Key 未配，知识库模式明示。


## 去 AI 味可检查清单（2026-12-30 浩哥「去AI味没落实」全站审计后定版）

每轮改 UI 逐项过，任一命中即改，不许只写规范不落实：

- [ ] **空**：大面（Hero/登录/空状态）有没有被真实内容填充？玻璃卡内文字只占一角、单封面漂在虚空、指示点独占一带 = 不合格。填充只用真实数据（统计真数/真实封面/真实入口），无数据整项隐藏，禁止编造指标凑数。
- [ ] **白卡套白卡**：`card-surface` 无边框（靠表面阶梯）；卡内不再套带框小卡（库存三小卡、价格胶囊框、试读条与按钮重复入口都已删）。一屏同级卡 ≤ 一层。
- [ ] **胶囊泛滥**：`btn-primary` 圆角 8px；胶囊只留 Hero CTA、登录提交、搜索框、圆形图标按钮、状态点。标签/徽标/热门词/快捷问句一律纯文字或下划线链，不做胶囊。grep `rounded-full` 逐处能说清理由。
- [ ] **玻璃套娃**：液态玻璃只在导航、Hero 文案卡、登录表单、聊天窗、试读抽屉；详情购买区/价格/Tab/推荐区/搜索联想下拉不用玻璃。流动渐变只 Hero+登录两处。
- [ ] **英文眉题**：无 eyebrow 工具类、无 tracking 大字距英文小字（页脚 ZHIJIAN BOOKS 已删）、无技术栈炫耀文案（Vue/Spring 字样不进页脚）、后台状态不露英文枚举（PENDING/stock=null 已删）。
- [ ] **按钮墙**：一处主 CTA 一个；次动作描边或文字链；同义入口只留一个（试读入口详情页只留按钮+目录区）。每卡黑按钮墙靠 8px 圆角+价格大数字分层。
- [ ] **分割线乱框**：区块靠留白与底色分区；标题不加竖线装饰条（已全删）；Tab 用下划线不用胶囊容器；表格/目录行分隔线保留（语义需要）。
- [ ] **杂乱小字**：正文最小 12px、辅助最小 11px（`text-[10px]` 全站清零）；口径说明一句话说完，长口径进日志不进界面；同一信息不重复标注（分类行与 Hero 分类入口二选一、热门词只出现一处）。
- [ ] **红绿标签**：全站无红色配色；状态/库存/评分纯文字，试读冷青蓝文字；无彩色徽标墙（可试读徽标已改纯文字）。
- [ ] **紫渐变/发光球/emoji 图标**：零容忍；流动渐变锁冷蓝青。图标一律 inline SVG。
- [ ] **居中千篇一律**：登录左品牌右表单、注册/空状态左对齐、空状态不套全宽卡不重复 Logo；整页 fade-up 已删（`animate-in` 只留 toast/菜单/聊天）。
- [ ] **截图验收**：桌面+移动逐页截图冷眼看密度/空/套娃/裁切，附修改前后对比；未验证项如实写。

## 设计资源仓借鉴（2026-12-30 浩哥转发 20 仓，核实后只借原则）

核实（GitHub API，未盲装未执行陌生代码）：Canvas UI/Motion Skills/scroll-craft/animate/Maple Mono(OFL)/Mona Sans(OFL)/Departure Mono/Pattern Craft/3dviz-pro-max 等真实存在；部分仓 API 限流未核 license、Figma-to-Code 路径 404，如实标注不引用。借：Dribbble 分屏「戏剧在艺术面板、表单列安静」+ Stripe 白卡于色带 + Mona Sans 字阶原则（中文仍系统黑体，不硬塞西文字体）+ Pattern Craft 纹理克制 + Morphicons 弹簧微交互原则（CSS transform 实现）+ Canvas UI 流动面原则（现有 CSS 流动，不引 WebGL 库）。不碰：React 组件硬塞 Vue、3D/CozyClay/ThreeUI 进交易页、Fluent Emoji 当图标、像素字体、App Store 截图/Figma 转码工具链。认证面 v2 据此重做：左流动艺术面+真实书封、右近白实底窄栈表单。

## 空间系统（2026-12-30 浩哥「空间感不到位、好多留白」定版）

审计结论：容器并不窄（原 1400px），空主要在纵向——Hero/认证面板过高、区块间距 40–56px 叠加、元素尺寸小撑不起面、次级页 max-w-5xl 居中两侧空。整改原则：**收纵向、放大主体、栅格填满**，不是把留白全删（去 AI 味三条的留白分区保留，但留白必须有内容承托）。

- **容器分档**：wide 1520px（导航/主区/页脚同轴 `.site-container`，边距 16/24/32）；content 1280（列表/详情栅格内）；reading 1152（个人中心/地址 `.reading-container`，禁用 max-w-5xl 居中）；认证 1240。1440 视口内容宽 ≥1370，两侧空 ≤35px/边。
- **间距阶梯**：section 32/40px（原 40–56 收紧）、block 20、card 16；首页区块 mt-7~10、详情区块 mt-7、空状态 py-10（原 py-14）、后台空态 py-7~9。任一屏纵向纯空白带 ≤48px（Hero 内部除外且须有书封/统计承托）。
- **主体放大**：Hero 桌面高 448–500（原 480–540）、主封面 190–248px、书架条 88px、标题 38px；商品卡书名 15px/价格 24px/内边距 14；详情同类封面 56px、标题 28px；购物车封面 96px；认证面板高 520（原 640）、书封 138–164px、表单栈 440/560。
- **密度分区**：门面（Hero/认证艺术面）疏但有真实书封+统计填充；交易（商品流/详情/购物车）密，工具栏桌面单带（排序+价格同行，xl 起）；后台紧凑行、空态不撑高。
- **可检查**：截图量三件事——①两侧边距 ②首屏内容占比（Hero+商品流须同屏露出）③任一卡片内容占卡面积 <50% 即不合格。移动端边距 16、Hero 高 560、双列商品不变。
