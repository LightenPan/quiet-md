# Android Markdown 预览规格

状态：已实现（2026-11-28）。实现位于 `mobile/android/app/src/main/java/com/zhaoolee/notes/ui/markdown/`，
187 个 JVM 单元测试全绿，`assembleDebug` 零警告。

已知取舍：行内（非独占段落）的 wiki 嵌入图片显示为占位文本而非真图（AnnotatedString
无法内嵌 composable）；行内 `<img>` 在非独占段落不显示；块级数学的上下标用
BaselineShift 线性化近似，不做真正的错位布局；嵌套强调按就近闭合，非完整
CommonMark 定界符栈语义。

本规格定义 Android 客户端便签详情页"预览"模式渲染 Markdown 的完整行为。基准是
CommonMark/GFM 加上桌面 Quiet.md 导出的方言（`crates/core/src/markdown.rs`）：
同步到 Android 的笔记由桌面端生成，表格、`$$` 数学块、`<u>` 下划线、wiki 链接和
百分比编码图片路径都是真实数据。

## 1. 目标与非目标

### 1.1 目标

- 桌面端导出的任何 Markdown 文件在 Android 预览中结构正确、样式可读，无语法残渣。
- CommonMark/GFM 的常用语法全部正确解析：嵌套引用、嵌套列表、Setext 标题、
  缩进代码块、引用式链接、自动链接、多反引号行内代码、强调定界符规则。
- 图片按库内路径解析并显示位图；表格、行内/块级数学渲染为版面而非原始文本。
- 链接可点击打开；任务列表复选框可点击切换并写回正文。
- 全部为纯 Kotlin/Compose，不新增第三方依赖；解析与渲染分离，解析器可在 JVM 单测。

### 1.2 非目标

- 编辑功能：预览是只读渲染 + 任务复选框切换，不做块编辑器。
- Mermaid 图表渲染（显示源码）、HTML 块语义化（见 §3.7）、完整 LaTeX（只实现
  常用子集，见 §3.6）。
- 横向滑动表格的列宽编辑、图片缩放查看器等增强交互。

## 2. 架构

```text
MarkdownPreview(markdown, noteDir, libraryRoot, callbacks)   <- ui/screens/NoteEditScreen
  |
  +- MarkdownParser   块级解析：行序列 -> MdDocument（容器递归）
  +- MarkdownInline   行内解析：字符串 -> List<MdInline>（递归、定界符匹配）
  +- MarkdownPreview  分发渲染 + 链接/脚注交互
  +- MarkdownBlocks   标题/段落/引用/列表/代码块渲染（含语法高亮）
  +- MarkdownTable    表格渲染
  +- MarkdownImage    图片解析、加载、渲染
  +- MarkdownMath     LaTeX 子集：块级排版 + 行内线性化
  +- MarkdownEmoji    emoji 短码表（由 crates/core/src/emoji.tsv 生成）
```

文件分工（也是并行实现的边界）：

| 文件 | 职责 |
| --- | --- |
| `MarkdownAst.kt` | AST 数据类型、`parseMarkdown` 签名、公共 API 签名 |
| `MarkdownParser.kt` | 块级解析器实现 |
| `MarkdownInline.kt` | 行内解析器实现 |
| `MarkdownEmoji.kt` | `EMOJI_SHORTCODES` 映射 |
| `MarkdownPreview.kt` | 入口 composable、块分发、行内 -> AnnotatedString、链接点击、脚注 |
| `MarkdownBlocks.kt` | 标题、列表、引用、代码块 composable、语法高亮 |
| `MarkdownTable.kt` | 表格 composable |
| `MarkdownImage.kt` | 图片 composable、路径解析、异步加载缓存 |
| `MarkdownMath.kt` | LaTeX 解析与排版 composable、行内线性化 |

`MarkdownAst.kt` 中的公共 API 是并行实现的契约，先冻结，签名不得擅自变更。

## 3. 语法矩阵

### 3.1 块级元素

| 语法 | 渲染 | 备注 |
| --- | --- | --- |
| `#`~`######` ATX 标题 | H1 28sp -> H6 13sp 递减，加粗 | 支持闭合 `#`；# 后无空格按 CommonMark 不算标题 |
| Setext 标题（`===`/`---` 下划线） | 同 H1/H2 | 段落紧跟的下划行 |
| 段落 | bodyLarge，行高 26sp | 软换行显示为空格，硬换行（行尾两空格或 `\`）显示换行 |
| 围栏代码块 ``` / ~~~ | 圆角面板 + 等宽字体 + 语法高亮 + 横向滚动 | info string 首词为语言名 |
| BBCode 代码块 `[code]…[/code]`（独占一行） | 同围栏代码块 | 为知笔记抓取的博客园/CSDN 页面方言；`[code=lang]` 首词为语言名；几乎每行都是"行号+空格"前缀时剥掉行号；未闭合时吸收到文末；紧跟其后的独占一行"复制代码"（网页按钮残渣）丢弃 |
| 缩进代码块（4 空格/Tab） | 同上，无语言名 | 列表内缩进按相对缩进判断 |
| 引用 `>` | 左侧竖条 + 底色，递归渲染块级内容（嵌套引用/列表/标题均可） | 多层引用嵌套渲染为递进缩进的竖条 |
| 无序列表 `-` `*` `+` | 圆点/短横/方块按层级轮换，递归嵌套 | 按缩进与标记类型建嵌套树 |
| 有序列表 `1.` `1)` | 显示原始序号数字（start 起始值生效） | 嵌套同上 |
| 任务列表 `- [ ]` `- [x]` | 复选框图标 | 可点击，见 §5.3 |
| 表格（GFM 管道） | 见 §3.4 | |
| 数学块 `$$ … $$` | 见 §3.6 | 独立行 `$$` 开始、`$$` 结束；也支持单行 `$$x$$` |
| 图片块（独占一段的 `![alt](src)`） | 见 §3.5 | 段落中只有图片时升级为块级 |
| 分隔线 `---` `***` `___` | HorizontalDivider | 三个以上字符 |
| 脚注定义 `[^id]: text` | 从正文移除，集中渲染在文末脚注区 | 可多行（续行缩进） |
| HTML 块 | 标签剥离、`<br>`->换行后按纯文本段落渲染 | `<!-- 注释 -->` 整块丢弃 |
| 链接引用定义 `[id]: url "title"` | 不渲染，供行内解析查表 | |

段落懒续行（lazy continuation）：列表/引用内未加前缀的续行并入当前段落。
块解析的容器递归：引用和列表项的子内容用递归下降解析，缩进去掉后再走完整
块级规则，因此引用里可以有表格、列表里可以有代码块。

### 3.2 行内元素

| 语法 | 渲染 |
| --- | --- |
| `**bold**` `__bold__` | 加粗，可嵌套 |
| `*italic*` `_italic_` | 斜体；`_` 词内两侧是字母数字时不算强调（CommonMark 规则），`snake_case` 原样显示 |
| `***bold-italic***` | 粗斜体；定界符按最长匹配优先 |
| `~~strike~~` | 删除线 |
| `` `code` ``、```` ``code`` ```` | 等宽 + 底色；n 个反引号定界需 n 个闭合；内部含空格时首尾各剥一个 |
| `[label](url "title")` | 主色 + 下划线，可点击 |
| `[label][ref]`、`[label][]`、`[label]` 折叠引用 | 查引用定义表，同上行内链接 |
| `<https://url>` `<mail@x>` | 自动链接，可点击 |
| 裸 URL `https://…` `www.…` | GFM 自动链接扩展，可点击 |
| `![alt](src)` | 行内图片占位图标 + alt；若独占段落则升级为块级图片 |
| `$…$` 行内数学 | 线性化排版（§3.6） |
| `[[page]]` `[[page\|alias]]` `[[page#heading]]` | 主色文本（wiki 风格，不可跳转但可点击回调） |
| `![[image.png]]` `![[image.png\|300]]` | wiki 嵌入图片：独占段落 -> 块级图片；行内 -> 占位 |
| `<u>` `<sup>` `<sub>` `<mark>` `<br>` | 下划线 / 上标 / 下标 / 高亮 / 换行；成对标签内容继续解析 |
| 未知行内 HTML 标签 | 标签本身剥除，内容保留（如 `<span>x</span>` -> `x`） |
| `==highlight==` | 黄色高亮 |
| `^sup^` `~sub~` | 上标 / 下标（单字符定界，内部不含空格） |
| `[^id]` | 上标序号（按首次引用顺序编号），文末列定义 |
| `:shortcode:` | 查 `EMOJI_SHORTCODES`，命中替换为 emoji，未命中原样 |
| `\` + ASCII 标点 | 转义为字面字符 |

行内解析器为递归下降：遇到定界符先尝试最长匹配（`***` 优先于 `**` 优先于 `*`），
定界符不匹配时按字面输出。嵌套内容递归解析，粗体里的行内代码、链接里的粗斜体
都必须正确。`|` 在表格单元格内需要 `\|` 转义（解析表格时先切分后反转义）。

### 3.3 桌面方言兼容（必须全部通过）

`crates/core/src/markdown.rs` 的以下导出形式必须正确渲染：

- 表格管道语法（单元格内可含 `**`、链接、行内代码、附件文件名）
- `$$\n…\n$$` 显示数学与 `$…$` 行内数学
- `<u>…</u>` 下划线
- `[[target|alias]]`、`[[page#heading]]` wiki 链接
- `![alt](img/a%20b.png)` 百分比编码图片路径、`<img src=… width=…>` HTML 图片
  （按块级图片处理，`width`/`height` 像素属性生效）
- 标题行内序号（`Heading seq_auto` 不导出，无需处理）

### 3.4 表格

- GFM 管道语法：表头行 + 分隔行（`---`、`:--`、`--:`、`:-:` 对齐），行列数不齐时
  缺省为空单元格，多余截断。
- 单元格内容走完整行内解析（粗体、链接、代码、数学）。
- 渲染：横向滚动的网格；表头加粗、带底色；列宽按内容自适应（IntrinsicSize），
  最小 64dp，最大 240dp 截断换行；细边框/斑马纹按 Material `surfaceVariant`。
- 对齐：左/中/右作用于单元格文本。

### 3.5 图片

路径解析顺序（`MarkdownImage.kt`）：

1. `http(s)://` 不加载，显示占位（离线优先，不做网络请求）。
2. percent-decode（`%20` -> 空格，UTF-8）。
3. 去掉 `./` 前缀后：若文件存在于 `<noteDir>/<src>` 用之；否则若存在于
   `<libraryRoot>/<src>` 用之；否则在 `<libraryRoot>/.assets/` 按文件名查找。
4. wiki 嵌入 `![[name]]`：先按 3 查找 `name`，再在库内递归按文件名搜索
   （跳过 `.trash`、`.quiet`，含 `.assets`），缓存结果。`|300` 后缀表示宽度 px。
5. 均失败：显示"图片缺失"占位（图标 + alt/文件名文本）。

渲染：异步在 IO 线程用 `BitmapFactory` 解码（remember + produceState，按路径缓存），
宽度适配版面（fillMaxWidth，保持宽高比），`width`/`height` 指定时按其像素值
（乘 density）显示，居中。加载中显示浅色占位块。`alt` 非空时在图片下方以
labelSmall 居中显示为题注。

### 3.6 数学

LaTeX 子集（覆盖笔记常见写法）：

- 上下标 `^{}` `_{}`、分数 `\frac{}{}`、根号 `\sqrt{}` `\sqrt[n]{}`
- `\sum` `\prod` `\int` `\lim` 上下限
- 希腊字母 `\alpha`…`\omega` 及大写、`\infty` `\partial` `\nabla` `\pm` `\times`
  `\cdot` `\leq` `\geq` `\neq` `\approx` `\in` `\subset` `\cup` `\cap` `\forall`
  `\exists` `\rightarrow` `\Rightarrow` `\leftrightarrow` `\ldots` `\cdots` 等常用符号
- `\text{}` `\mathrm{}` `\mathbf{}` `\mathit{}`、`\left(` `\right)` 等可变定界符
- `\begin{matrix|pmatrix|bmatrix} … \end{…}` 矩阵、`\\` 换行、`&` 分列
- `\begin{aligned}` 按矩阵处理
- 未知命令：去掉反斜杠按文本显示（如 `\foo` -> `foo`），不破坏其余排版

块级数学（`MarkdownMath.kt` 的 `LatexBlock` composable）：用 Compose 基础布局
（Row/Column/Canvas）排版，分数画分数线，根号画根号符号，上下标错位排列；
居中显示，必要时横向滚动。

行内数学：`linearizeLatex` 把源码线性化为 AnnotatedString——上下标用
BaselineShift + 缩小字号，分数写成 `a/b` 形式（分子分母递归线性化、加括号），
符号按表替换，保留可读的近似排版。不追求块级精度。

### 3.7 限制（有意为之）

- HTML 块不做语义渲染：剥标签后按纯文本，脚本样式标签整块丢弃。
- Mermaid 代码块（```mermaid）渲染为普通代码块。
- 引用式链接定义、脚注定义自身不出现在正文。

## 4. 公共 API（契约）

```kotlin
// MarkdownAst.kt
sealed interface MdInline  // 行内节点
sealed interface MdBlock   // 块级节点
data class MdDocument(val blocks: List<MdBlock>, val footnotes: List<MdFootnote>)

fun parseMarkdown(markdown: String): MdDocument            // 全量解析入口

// MarkdownEmoji.kt
val EMOJI_SHORTCODES: Map<String, String>                  // "smile" -> "😄"，>=600 常用项

// MarkdownMath.kt
fun linearizeLatex(src: String): AnnotatedString           // 行内数学
@Composable fun LatexBlock(src: String, modifier: Modifier = Modifier)  // 块级数学

// MarkdownImage.kt
interface MarkdownImageResolver { fun resolve(src: String): File? }   // src 为原始路径
class LibraryImageResolver(noteDir: File, libraryRoot: File) : MarkdownImageResolver
@Composable fun MarkdownImage(src: String, alt: String, width: Int?, height: Int?,
                              resolver: MarkdownImageResolver?, modifier: Modifier = Modifier)

// MarkdownTable.kt
@Composable fun MarkdownTable(table: MdTable, modifier: Modifier = Modifier)

// MarkdownBlocks.kt
@Composable fun CodeBlockView(block: MdCodeBlock, modifier: Modifier = Modifier)
@Composable fun ListBlockView(block: MdListBlock, onToggleTask: (MdListItem) -> Unit)

// MarkdownPreview.kt
@Composable fun MarkdownPreview(
    markdown: String,
    modifier: Modifier = Modifier,
    noteDir: File? = null,
    libraryRoot: File? = null,
    onOpenLink: (String) -> Unit = {},
    onWikiLink: (String) -> Unit = {},
    onToggleTask: (line: Int, checked: Boolean) -> Unit = { _, _ -> },
)
```

AST 关键节点（完整定义在代码内）：

```
MdBlock:
  Heading(level, inlines)
  Paragraph(inlines)
  BlockQuote(children: List<MdBlock>)
  CodeBlock(language?, code, indented: Boolean)
  ListBlock(ordered, start, items: List<MdListItem>)   MdListItem(checked?, line, children)
  Table(header: List<List<MdInline>>, aligns, rows)    -> MdTable
  MathBlock(latex)
  ImageBlock(src, alt, width?, height?)
  HtmlBlock(text)   // 剥标签后的纯文本
  HorizontalRule

MdInline:
  Text(text) / Span(children, bold, italic, strike, underline, highlight, sup, sub)
  CodeSpan(text) / Link(label: List<MdInline>, url) / Image(alt, src)
  InlineMath(latex) / WikiLink(target, label, embed: Boolean)
  FootnoteRef(index) / LineBreak / SoftBreak
```

`MdListItem.line` 是任务复选框写回所需的源行号（0 基，原文行）。

## 5. 交互

### 5.1 链接

`[label](url)`、自动链接、裸 URL 使用可点击命中区；点击调 `onOpenLink(url)`，
默认实现 `Intent(ACTION_VIEW)` 并对 `mailto:` 兼容。相对路径链接（笔记间链接）
调 `onWikiLink`/`onOpenLink` 原样上抛，预览不做文件解析。

### 5.2 脚注

正文中的 `[^id]` 渲染为上标编号（按首次出现顺序从 1 编号）；文末横线分隔的
脚注区按编号列出定义文本（行内解析渲染）。未使用的定义不显示；
引用了未定义的 id 时按原文显示。

### 5.3 任务复选框

点击复选框调 `onToggleTask(line, !checked)`；`NoteEditScreen` 实现为按行替换
正文中的 `[ ]`/`[x]` 并沿用现有自动保存路径（updateBody）。预览随后因
markdown 变化重组，无需本地乐观状态。

### 5.4 图片

非交互，仅展示。缺失图片占位可点击无动作。

## 6. 语法高亮

`CodeBlockView` 内置轻量 tokenizer（正则分段），语言按 info string 首词小写匹配：

- 支持：kotlin/java、python、rust、javascript/typescript/js/ts、
  json、xml/html、bash/sh/shell、sql、yaml/yml、c/cpp、go
- 分组：关键字、字符串、注释、数字、类型/函数名、标点；配色取自 Material
  colorScheme（primary/tertiary/error 等）派生的固定色板，深浅色自适应
- 未识别语言：纯等宽文本无高亮；mermaid 正常按文本高亮显示源码

## 7. 测试要求

全部 JVM 单元测试（app/src/test），不依赖 Android 框架的部分（解析器、
路径解析、数学线性化）必须直接可测：

- `MarkdownParserTest`：块级矩阵每行至少一例；嵌套引用/列表、Setext、缩进代码、
  表格对齐、脚注、HTML 块、桌面方言样本（取自 crates/core/src/markdown.rs 测试串）
- `MarkdownInlineTest`：行内矩阵每行至少一例；snake_case 不斜体、`***` 粗斜体、
  定界符嵌套、多反引号、转义、wiki 链接、emoji、引用式链接查表
- `MarkdownImageTest`：路径解析优先级（临时目录构造真实文件）
- `MarkdownMathTest`：线性化上下标/分数/符号替换
- 现有 `MarkdownPreviewTest` 按新 AST 更新，不得删除语义覆盖

渲染层以 Compose 预览人工核验为准，不要求 androidTest。

## 8. 集成点

`NoteEditScreen`：构造 `MarkdownPreview` 时传入
`noteDir = File(libraryRoot, note.relativePath).parentFile`、
`libraryRoot = File(filesDir, "Quiet.md")`（经 `NoteViewModel` 暴露，禁止在 UI 层
自行拼路径）与 `onToggleTask` 实现。

## 9. 验收标准

1. `gradlew testDebugUnitTest` 全绿。
2. `gradlew assembleDebug` 编译通过、零警告（与既有代码同标准）。
3. 用桌面导出测试串（markdown.rs 中 `markdown_files_round_trip` 的样本）渲染：
   表格成网格、图片占位/显示、数学成排版、wiki 链接着色，无任何原始语法残留。
4. 性能：10 万字文档解析 + 首次渲染 < 500ms（JVM 测试粗测解析时间即可），
   解析结果按 `remember(markdown)` 缓存，重组不重复解析。
