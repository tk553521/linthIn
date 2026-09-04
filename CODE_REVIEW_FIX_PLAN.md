# 林拼音输入法代码审查与修复执行计划

> 面向后续执行修复的轻量级模型。本文是可执行任务书，不是概念性建议。

## 1. 任务目标

修复当前 Android/Kotlin 输入法中的输入正确性、候选排序、用户词频一致性、敏感字段处理、生命周期、Unicode 删除、暗色模式和无障碍问题，并补齐最低限度的自动化测试。

当前基线：

- 工程根目录：`F:\搞事情\linthIn`
- `:app:assembleDebug` 已通过。
- `:app:lintDebug` 已通过，基线为 0 errors / 27 warnings。
- `:app:testDebugUnitTest` 当前为 `NO-SOURCE`，即没有单元测试。
- `emulator-5554` 曾处于 `offline`；没有在线设备时，不要声称已完成真机或模拟器交互验证。
- 当前目录没有 Git 元数据；不要执行提交、回退或依赖 Git diff 的操作。

## 2. 执行规则

1. 严格按阶段执行。每完成一个阶段，先运行该阶段测试，再开始下一阶段。
2. 不要顺手重写整个输入法、换 UI 框架、引入数据库或大型依赖。
3. 不要改 `applicationId`、`namespace`、minSdk、targetSdk 或词典文件格式。
4. 保持 Java/Kotlin 17；不要降低或升级工具链，除非构建本身要求。
5. 任何输入字段都不得因修复而泄露、学习或显示密码内容。
6. 所有 UI 图标仅使用 Lucide 图标语义。Android 原生项目可把 Lucide SVG path 转为 VectorDrawable；不得用 emoji、Unicode 三角形或文本字符充当图标。
7. 不要用 `finishComposingText()` 删除 composing 文本。它的语义是“结束并保留/定稿组合文本”。
8. 修改现有文件前先读取完整文件，保留无关行为。文件采用 UTF-8。
9. 如果某项必须改动本文未列出的文件，可以改，但要在交付说明中解释原因。
10. 若自动化测试不适合覆盖 `InputMethodService`/`InputConnection`，必须留下可重复的手工测试步骤，不能以“构建通过”代替行为验证。

## 3. 统一验收命令

PowerShell 中从仓库根目录执行：

```powershell
.\gradlew.bat testDebugUnitTest lintDebug assembleDebug --stacktrace
```

如果依赖已经缓存且网络不可用，可以增加 `--offline`。最终要求：

- `testDebugUnitTest` 有实际测试被执行，不再是 `NO-SOURCE`。
- 所有测试通过。
- Lint 保持 0 errors，且不能增加新的 warnings。
- Debug APK 生成于 `app\build\outputs\apk\debug\app-debug.apk`。

## 4. 阶段 A：建立测试接缝和回归基线

### A1. 添加测试依赖

修改：

- `app/build.gradle.kts`

至少加入：

```kotlin
testImplementation("junit:junit:4.13.2")
```

只有在确实为 Android 生命周期测试采用 Robolectric 时才增加 Robolectric；纯引擎逻辑优先使用普通 JVM 测试。

### A2. 解耦引擎的 Android 依赖

建议新增：

- `app/src/main/java/com/linthin/pinyinime/engine/DictionaryLookup.kt`
- `app/src/main/java/com/linthin/pinyinime/engine/UserScoreLookup.kt`

最小接口：

```kotlin
interface DictionaryLookup {
    fun exact(pinyin: String): List<DictEntry>
    fun prefix(pinyin: String, limit: Int): List<DictEntry>
    fun singles(pinyin: String): List<DictEntry>
    val maxPinyinLength: Int
}

interface UserScoreLookup {
    fun score(word: String, pinyin: String = ""): Int
}
```

让 `PinyinDictionary` 实现 `DictionaryLookup`，让 `UserDictionary` 实现 `UserScoreLookup`，让 `PinyinEngine` 构造函数依赖接口。测试使用内存 fake，不要为了普通 JVM 测试构造 Android `Context`。

验收：现有应用编译通过，`PinyinEngine` 可在 JVM 测试中使用 fake dictionary 和 fake score store。

## 5. 阶段 B：修复候选查询和消费长度

### B1. 修复候选去重时的 `matchedLength`

文件：

- `app/src/main/java/com/linthin/pinyinime/engine/PinyinEngine.kt`

当前问题：同一个词先由短前缀加入后，后续同分但覆盖更长输入的结果不会替换它。选择候选时会只消费部分拼音。

修改内部 `addAll()` 的更新条件：

```kotlin
val shouldReplace = existing == null ||
    score > existing.frequency ||
    (score == existing.frequency && matchedLen > existing.matchedLength)
```

写入前将长度限制在有效范围：

```kotlin
matchedLen.coerceIn(1, input.length)
```

必须保持以下不变量：

- 所有返回候选满足 `1 <= matchedLength <= rawInput.length`。
- `matchedLength` 表示应从原始输入缓冲中消费的字符数，不是模糊替换后的拼音长度。
- 同词同分时保留更大的 `matchedLength`。

### B2. 修复模糊音结果映射

文件：

- `app/src/main/java/com/linthin/pinyinime/engine/PinyinEngine.kt`
- 必要时 `app/src/main/java/com/linthin/pinyinime/engine/FuzzyPinyin.kt`

当前问题：模糊分支对多音节词统一传入 `firstLen`。例如 fuzzy 开启时，`zongguo` 的“中国”可能只消费 `zong`。

要求：为模糊候选计算它实际覆盖的原始输入长度。不要继续对所有 `dictionary.prefix(alt, ...)` 结果直接使用 `firstLen`。

可采用的最小策略：

1. 保存原始首音节 `first` 以及 `rest = input.substring(first.length)`。
2. 对每个 `alt` 和命中的 `entry.pinyin`，确认 `entry.pinyin.startsWith(alt)`。
3. 取 `suffix = entry.pinyin.removePrefix(alt)`。
4. 若 `rest.startsWith(suffix)`，消费 `first.length + suffix.length`。
5. 若 `suffix.startsWith(rest)`，说明候选补全当前未完成尾部，消费整个 `input.length`。
6. 无法映射到原输入时，不加入该模糊候选，不能猜一个长度。

验收用例：

- `nihaoma` 中“你好”的 `matchedLength == 5`。
- `womena` 中“我们”的 `matchedLength == 5`。
- `zhongguoren` 中“中国”的 `matchedLength == 8`。
- fuzzy 开启时，`zongguo` 中“中国”的 `matchedLength == 7`。
- fuzzy 开启时，`zongguoren` 中“中国”的 `matchedLength == 7`。

### B3. 修复全局 Top-K 前缀查询

文件：

- `app/src/main/java/com/linthin/pinyinime/engine/PinyinDictionary.kt`

当前问题：`prefix()` 遍历 `ConcurrentHashMap` 时，一旦结果数达到 `limit` 就提前返回，导致尚未扫描到的高频词完全缺席，而且结果依赖哈希遍历顺序。

要求：

1. 遍历所有 `key.startsWith(pinyin)` 的条目。
2. 按词语去重；同一词保留基础词频更高的条目。
3. 加入稳定的 tie-breaker，例如依次按 `frequency desc`、`pinyin asc`、`word asc`。
4. 只有完成全量遍历、去重和排序后才能 `.take(limit)`。
5. `pinyin.isEmpty()` 或 `limit <= 0` 返回空列表。

当前词典规模较小，先采用正确且容易验证的全扫描实现。不要在本阶段引入复杂 Trie。

验收用例：

- `prefix("b", 40)` 必须包含 `bu / 不 / 20000`。
- `search("b", 30)` 不得因为哈希遍历顺序遗漏“不”。
- 将同一批 fake 条目以不同顺序插入，结果必须完全一致。
- 同一词存在多个拼音/频率时保留最高频条目。

### B4. 限制搜索成本

文件：

- `app/src/main/java/com/linthin/pinyinime/engine/PinyinDictionary.kt`
- `app/src/main/java/com/linthin/pinyinime/engine/PinyinEngine.kt`
- `app/src/main/java/com/linthin/pinyinime/PinyinImeService.kt`

要求：

- `PinyinDictionary.maxPinyinLength` 返回词典最长 key 长度。
- `PinyinEngine.search()` 的 progressive 查询在累计 key 超过 `maxPinyinLength` 后停止继续查找。
- 软键和硬件字母输入都走同一个 `appendPinyin(ch)` 方法。
- 设 `MAX_COMPOSING_LENGTH = 64`。达到上限时先正确提交当前 raw composing，再开启新的 composing；不得无限增长。
- 不要写依赖设备耗时的脆弱测试；用 fake dictionary 统计查询次数和长度边界。

### B5. 必须新增的 JVM 测试

建议路径：

- `app/src/test/java/com/linthin/pinyinime/engine/PinyinEngineTest.kt`
- `app/src/test/java/com/linthin/pinyinime/engine/PinyinDictionaryTest.kt`

至少覆盖：

- 同词同分保留最长 `matchedLength`。
- 正常短语消费准确前缀。
- 模糊短语映射回原输入长度。
- 所有候选长度在输入范围内。
- 前缀结果为全局 Top-K，且与插入顺序无关。
- progressive 查询不会超过词典最长 key。

阶段 B 完成条件：上述测试通过，且不得只修改排序而遗漏消费长度语义。

## 6. 阶段 C：修复 composing 上屏语义

核心文件：

- `app/src/main/java/com/linthin/pinyinime/PinyinImeService.kt`

### C1. 不再用 `finishComposingText()` 作为提交前清理

当前高风险逻辑：`commitTextDirect()` 先调用 `finishComposingText()`，再 `commitText()`。这可能先定稿原始拼音，再追加候选词。

将提交操作明确拆成两类：

```kotlin
private fun commitComposing(text: String): Boolean {
    return currentInputConnection?.commitText(text, 1) == true
}

private fun commitDirect(text: String): Boolean {
    // 调用者必须保证没有本 IME 管理的 active composing。
    return currentInputConnection?.commitText(text, 1) == true
}
```

两者都不要在 `commitText()` 前调用 `finishComposingText()`。方法名称不同是为了约束调用语义，不是要求内部实现必须复杂。

以下场景存在 composing 时必须调用 `commitComposing(...)`：

- 点击候选。
- 空格提交首选或 raw 拼音。
- 回车提交 raw 拼音。
- 中英模式切换前提交 raw 拼音。
- 达到 composing 长度上限时提交 raw 拼音。
- 输入符号/英文字符前先提交 raw 拼音。

### C2. 部分候选的正确顺序

`commitCandidate(candidate)` 必须按以下顺序处理：

1. 读取并校验 `matchedLength`。
2. 用 `commitComposing(candidate.word)` 替换编辑器中的整个 active composing span。
3. 只有提交成功后才学习词频。
4. 从内存 `composing` 删除已消费前缀。
5. 如果仍有剩余拼音，调用 `refreshCandidates()`，由 `setComposingText()` 建立新的 composing span。
6. 如果没有剩余，只清理内存和 UI，不再调用 `finishComposingText()`。

说明：即使候选只消费输入前缀，第 2 步也会先用汉字替换整个旧 composing，随后第 5 步把剩余 raw 拼音重新设为 composing，最终结果才会是“已提交汉字 + 剩余预编辑拼音”。

### C3. 新增真正的取消组合操作

新增类似：

```kotlin
private fun cancelComposingInEditor() {
    if (composing.isNotEmpty()) {
        currentInputConnection?.setComposingText("", 1)
        currentInputConnection?.finishComposingText()
    }
    clearInternalComposingState()
}
```

其中 `clearInternalComposingState()` 只清 `StringBuilder`、候选和 UI，不触碰编辑器。

要求：

- `setComposingToIc("")` 不得只调用 `finishComposingText()`；空文本代表取消/移除时应先用空 composing 替换。
- 清内部状态和清编辑器状态必须是两个可区分的操作。
- 若 `currentInputConnection` 为 null，也要清内部状态，避免状态泄漏到下一个字段。

### C4. 行为验收

必须在真实 `EditText` 或可靠的 fake `InputConnection` 上验证：

- 输入 `nihao` 选择“你好”，最终严格为 `你好`，不能是 `ni'hao你好` 或 `nihao你好`。
- 关闭空格上首选后，空格提交 raw 拼音只出现一次。
- 回车提交 raw 拼音只出现一次。
- 选择部分候选后，结果为“已提交汉字 + 剩余 composing”，剩余拼音没有丢失或重复。
- 输入字母后再输入逗号/句号，raw 拼音只被提交一次，符号随后出现。

## 7. 阶段 D：修复输入会话、敏感字段和按键处理

### D1. 解析 `EditorInfo`

文件：

- `app/src/main/java/com/linthin/pinyinime/PinyinImeService.kt`

在 `onStartInput()` 中解析并缓存：

- `inputType and InputType.TYPE_MASK_CLASS`
- `inputType and InputType.TYPE_MASK_VARIATION`
- `imeOptions`

至少建立以下 session flag：

```text
legacyKeyMode
sensitiveInput
learningAllowed
chineseComposingAllowed
```

规则：

- `legacyKeyMode = inputType == InputType.TYPE_NULL`。
- 密码包括 text password、visible password、web password、number password。
- `sensitiveInput = isPassword`。
- `learningAllowed = !sensitiveInput && 未设置 IME_FLAG_NO_PERSONALIZED_LEARNING`。
- 仅普通文本字段允许中文 composing。
- email、web email、URI、密码、数字、电话、日期时间字段不显示中文候选，不进行中文 composing。
- 密码字段不得显示 raw composing，不得调用 `UserDictionary.boost()`。
- 数字、电话、日期时间字段只能输出适合字段的字符。若当前自绘布局暂时没有专用布局，至少强制直接输入并过滤不合法输出；不要插入中文标点。
- `TYPE_NULL` 使用 `sendDownUpKeyEvents()` / `sendKeyChar()` 兼容旧编辑器，不依赖 composing API。

### D2. 生命周期边界

要求：

- `onFinishInputView(finishingInput)`：仅取消键盘待执行触摸任务并收起候选网格；不要用 `finishComposingText()` 定稿 raw 拼音。
- 新增/覆盖 `onFinishInput()`：取消当前 composing、清 session 状态，然后调用 `super.onFinishInput()`。
- `onStartInput()`：进入新 editor 前清掉旧 session 的内部状态和旧 editor composing；新会话重置符号页为 `LETTERS`、`shiftOn=false`、`capsLock=false`。
- subtype 策略二选一，优先选简单方案：删除 `res/xml/method.xml` 中 `en_US` subtype，只保留应用内部“中/英”键。如果保留两个 subtype，则必须实现 `onCurrentInputMethodSubtypeChanged()` 并依据当前 subtype 初始化 `chineseMode`。不能保留当前“声明两个 subtype 但服务忽略 subtype”的状态。

### D3. 取消跨会话长按任务

文件：

- `app/src/main/java/com/linthin/pinyinime/keyboard/KeyboardView.kt`
- `app/src/main/java/com/linthin/pinyinime/PinyinImeService.kt`

给 `KeyboardView` 增加公开方法：

```kotlin
fun cancelPendingActions() {
    cancelRepeat()
    cancelLongPressCallback()
    pressedKeyIds.clear()
    activeKeyIndex = -1
    repeatFired = false
    longPressFired = false
    invalidate()
}
```

在 `onStartInput()`、`onFinishInputView()`、`onFinishInput()` 调用。确保按住退格后切换输入框，旧 Runnable 不能继续删除新字段内容。

### D4. Unicode 安全删除

文件：

- `app/src/main/java/com/linthin/pinyinime/PinyinImeService.kt`

规则：

- 内部 composing 只含 ASCII，可以继续删除最后一个 `Char`。
- 有选区时，用 `commitText("", 1)` 替换选区，并检查返回值。
- 无选区时先调用 `deleteSurroundingTextInCodePoints(1, 0)`。
- 如果返回 `false`，退回发送 `KEYCODE_DEL`，不要退回 `deleteSurroundingText(1, 0)`，以免拆开 surrogate pair。
- `TYPE_NULL` 直接发送 `KEYCODE_DEL`。

最低验收：文本为 `A😀B`，光标位于 emoji 后按退格，结果必须为 `AB`，不能留下半个 surrogate 或替换字符。

### D5. 收紧硬件键处理

文件：

- `app/src/main/java/com/linthin/pinyinime/PinyinImeService.kt`

规则：

- Ctrl、Alt、Meta 或其他快捷键交给 `super`。
- 英文/direct/`TYPE_NULL` 模式下普通物理字母交给系统，保留键盘布局、dead key、repeat 和快捷键语义。
- 只有“允许中文 composing 且无修饰键”时才消费物理字母。
- DEL、SPACE、ENTER 只有在本 IME 的 composing 非空时才消费；否则交给 `super`，保留编辑器原生行为。
- 若消费了 key-down，应记录 keyCode，并在 `onKeyUp()` 消费对应 key-up，避免 orphan key-up。
- 正确处理 `repeatCount`；普通字母不应因重复事件意外多次追加。

### D6. 必须执行的字段回归

- text password、visible password、web password、number password：无候选、无 composing 明文、无学习。
- 设置 `IME_FLAG_NO_PERSONALIZED_LEARNING`：候选可以工作，但用户词频不变化。
- number、phone、datetime、email、URI、`TYPE_NULL`：不能插入中文候选或不适合字段的中文标点。
- Ctrl+A/C/V、Alt/Meta 快捷键不被吞。
- 普通中文物理字母可组词；英文物理输入不重复。
- IME_ACTION_DONE/GO/SEARCH、`IME_FLAG_NO_ENTER_ACTION`、多行文本 Enter 分别保持合理行为。

## 8. 阶段 E：修复用户词频清除竞态

文件：

- `app/src/main/java/com/linthin/pinyinime/engine/UserDictionary.kt`
- `app/src/main/java/com/linthin/pinyinime/PinyinImeService.kt`
- `app/src/main/java/com/linthin/pinyinime/ui/SettingsActivity.kt`

### E1. 单一进程内所有者

给 `UserDictionary` 提供线程安全的共享入口，并只保存 `applicationContext`：

```kotlin
companion object {
    @Volatile private var instance: UserDictionary? = null

    fun get(context: Context): UserDictionary =
        instance ?: synchronized(this) {
            instance ?: UserDictionary(context.applicationContext)
                .also { instance = it }
        }
}
```

构造函数可以改为 private/internal。IME 和设置页都必须调用 `UserDictionary.get(...)`，不得在设置页继续 `UserDictionary(this).clear()`。

### E2. 使旧延迟任务失效

当前固定 `persistRunnable` 可能在清除后把旧内存数据写回。改为可取消的 pending Runnable，并加入 generation/token：

- 每次 `clear()` 增加 generation。
- 延迟任务捕获创建时的 generation；执行前不一致则退出。
- `clear()` 和 `flush()` 都取消并清空 pending Runnable。
- `clear()` 返回前必须同时清空内存和持久化数据。
- 普通防抖写可用 `apply()`；`clear()` 和关闭时的 `flush()` 使用同步 `commit()` 或等价可等待写入。
- 对 `boost()`、`score()`、`clear()`、`flush()`、`persist()` 使用一致的同步策略，避免 map 在持久化排序/清空过程中被并发修改。

### E3. 危险操作确认

设置页点击“清除用户词频”时先显示 `MaterialAlertDialogBuilder`：

- 标题和正文说明会重置个人排序。
- 取消按钮不执行任何操作。
- 确认后调用共享 `UserDictionary.clear()`，成功后再显示 Toast。
- 所有文本放在 `strings.xml`。

### E4. 测试和验收

至少新增：

- `boost -> clear` 后 `score == 0`。
- 已安排的旧 persist 在 `clear()` 后不得恢复数据。
- `clear()` 返回后 SharedPreferences 中没有旧数据。
- `flush()` 使用同步写入屏障。
- 设置页确认取消后数据不变；确认后当前仍在运行的 IME 排序立即重置。
- 等待超过 500ms、切换应用、销毁并重建 IME 后，旧数据仍不复活。

## 9. 阶段 F：暗色模式、无障碍和资源修复

本阶段必须遵守：Lucide-only、UI 中无 emoji、不得用 Unicode 箭头/三角形充当图标。该项目属于实用型输入法，不要求大规模视觉重设计；优先清晰、可读、可操作，并保持现有 Material 风格。

### F1. 修复 DayNight 语义色

文件：

- `app/src/main/res/values/colors.xml`
- 新增 `app/src/main/res/values-night/colors.xml`
- `app/src/main/res/values/themes.xml`
- `app/src/main/res/layout/activity_main.xml`
- `app/src/main/res/layout/activity_settings.xml`

要求：

- 主题补齐 `colorSurface`、`colorOnSurface`、`colorOnPrimary` 等语义属性。
- 主文字优先使用 `?attr/colorOnSurface`。
- 次要说明文字使用 `?android:attr/textColorSecondary` 或项目 day/night semantic token。
- 分隔线使用 day/night divider token，不要固定浅灰。
- 状态块背景/文字必须成对使用可读配色，例如 `colorPrimary` / `colorOnPrimary`。
- 测试 `EditText` 不得固定白色背景；优先保留 AppCompat 默认背景，并显式使用主题化 text/hint 颜色。
- Light 与 Dark 下普通正文和小字对比度至少 4.5:1，非文本控件至少 3:1。
- 不要为了修 Activity 暗色模式而破坏自绘键盘 enter key 的反向文字对比。

### F2. 设置项整行可点击且可读

文件：

- `app/src/main/res/layout/activity_settings.xml`
- `app/src/main/java/com/linthin/pinyinime/ui/SettingsActivity.kt`

最小实现：

- 给三个设置行添加 id：`row_fuzzy`、`row_space_commit`、`row_show_composing`。
- 行 `minHeight >= 48dp`、可点击，并使用 `?attr/selectableItemBackground`。
- 标题通过 `android:labelFor` 关联 Switch。
- Switch 提供对应设置名称的 `contentDescription`，作为唯一可访问/键盘焦点。
- 行点击执行对应 `switch.performClick()`，但行本身不要产生第二个 TalkBack 焦点。
- 点标题、摘要或开关都只能切换一次。

也可以改为 `SwitchPreferenceCompat`，但不要在没有必要时扩大重构面。

### F3. 候选展开按钮

文件：

- `app/src/main/res/layout/input_view.xml`
- `app/src/main/res/drawable/` 下新增 Lucide chevron VectorDrawable
- `app/src/main/res/values/strings.xml`
- `app/src/main/java/com/linthin/pinyinime/PinyinImeService.kt`

要求：

- 将 44dp 的 TextView 换为至少 48x48dp 的 ImageButton 或 MaterialButton。
- 使用 Lucide `chevron-down` / `chevron-up` path 转成 vector XML。
- 删除 `expand_candidates=▼` 和 `collapse_candidates=▲` 这种文本图标资源。
- 提供“展开候选”和“收起候选”的 content description 字符串。
- 展开状态同步更新 image、`contentDescription` 和 `isActivated`/`isSelected`。
- `collapseGrid()` 不得再硬编码箭头文本。

### F4. 其他无障碍/布局修复

- `activity_main.xml`：状态 TextView 增加 `accessibilityLiveRegion="polite"`。
- “测试输入”标题增加 id，并用 `labelFor` 关联测试 EditText。
- 测试 EditText 添加 `importantForAutofill="no"`。
- 抽取 `activity_main.xml` 中所有硬编码文本到 `strings.xml`。
- 展开候选的固定 180dp 网格在横屏/分屏可能裁掉键盘。至少增加 `values-land/dimens.xml` 的紧凑候选高度，或按可用高度限高；必须保证底部空格/确认行仍可见。
- 如果修改自绘 `KeyboardView` 的状态文字或虚拟无障碍节点，模式/Shift/Caps 变化时发送 `TYPE_WINDOW_CONTENT_CHANGED`，确保 TalkBack 获得新状态。

### F5. UI 验收

- 强制 Light/Dark 分别检查 Main、Settings 和输入法视图，没有白字白底或不可读说明文字。
- TalkBack 能读出“模糊拼音，开启/关闭”等名称和状态，没有匿名 Switch。
- 候选按钮触控区域至少 48dp，能读出“展开候选/收起候选”，图标和状态一致。
- 横屏、分屏和小屏下键盘底部主操作不被裁剪。
- UI 中没有新增 emoji 或 Unicode 文本图标。

## 10. 阶段 G：Manifest、入口和工程卫生

### G1. 修复系统设置入口

文件：

- `app/src/main/AndroidManifest.xml`

`res/xml/method.xml` 把 `SettingsActivity` 声明为系统 IME 设置页。系统设置由其他包通过显式组件启动，因此：

- 将 `SettingsActivity android:exported` 改为 `true`。
- 保持没有 intent-filter，避免成为隐式公共入口。
- 验证系统“语言与输入法 → 本输入法 → 设置/齿轮”能够打开该页面。

注意：这是对外暴露 Activity。设置页当前只包含本地偏好，不接受 Intent extras；后续若增加敏感操作，必须重新评估导出边界。

### G2. 备份排除规则

文件：

- `app/src/main/AndroidManifest.xml`
- 新增 `app/src/main/res/xml/data_extraction_rules.xml`
- 新增 `app/src/main/res/xml/backup_rules.xml`

保留 `android:allowBackup="false"`，并显式设置：

```xml
android:dataExtractionRules="@xml/data_extraction_rules"
android:fullBackupContent="@xml/backup_rules"
```

规则应明确排除 shared preferences、数据库、文件和外部文件，尤其是用户词频。完成后对应 Lint warning 应消失。

### G3. Launcher icon

文件：

- `app/src/main/AndroidManifest.xml`
- `app/src/main/res/mipmap-anydpi-v26/`
- 必要时新增 `app/src/main/res/mipmap-anydpi-v33/`

要求：

- `android:icon="@mipmap/ic_launcher"`。
- `android:roundIcon="@mipmap/ic_launcher_round"`。
- Android 13 主题图标需要 `<monochrome>`；使用与现有图标一致的 Lucide 风格单色 vector，不要引入其他图标集。

### G4. 小型工程卫生

可在所有高优先级任务通过后处理：

- `MainActivity.refreshStatus()` 不要用 `contains(packageName)` 判断当前 IME。用 `ComponentName.unflattenFromString()` 后精确比较 package/class。
- 若确认布局未使用 ConstraintLayout，可删除 `app/build.gradle.kts` 中显式的 ConstraintLayout 依赖。
- 清理 Lint 明确指出且确认未使用的资源；不要删除自绘键盘通过代码引用的颜色。
- 更新 README 的回车/候选行为，使其与最终实现一致。

## 11. 暂缓项：不要与高优先级修复混在一起

以下问题可以记录为后续任务，本轮不应阻塞核心修复：

- 用动态规划替换最长贪心分词。当前 `sange` 可能分为 `sang'e`；理想结果是 `san'ge`，同时 `xian` 应保持单音节。
- 决定词典中的 `ng 嗯`：将 `ng` 纳入合法音节规则，或删除/规范化该词条。
- `CandidateAdapter` 改为 `ListAdapter + DiffUtil`。
- 用 Trie 或预计算前缀索引替代全表前缀扫描。
- 更完整的 grapheme cluster/ZWJ emoji 删除；本轮最低要求是不能拆坏 UTF-16 surrogate。
- 对横屏候选区域做更精细的动态 `WindowInsets`/可用高度计算。

不要在修复 composing 或隐私问题时同时做上述架构重写。

## 12. 最终手工回归矩阵

在有在线 API 24+ 设备/模拟器时逐项执行并记录“通过/失败/未测试”：

| 编号 | 场景 | 预期 |
|---|---|---|
| M01 | `nihao` 点击“你好” | 最终仅为“你好” |
| M02 | `nihaoma` 选择“你好” | “你好”已提交，`ma` 保持 composing |
| M03 | fuzzy 开启，`zongguo` 选“中国” | 最终仅为“中国” |
| M04 | 空格提交首选 | 不重复 raw 拼音 |
| M05 | 关闭空格首选后按空格 | raw 拼音仅提交一次 |
| M06 | composing 中按回车 | raw 拼音仅提交一次 |
| M07 | composing 中按返回隐藏键盘再显示 | 不意外定稿，不泄漏到新字段 |
| M08 | 快速切换两个输入框/应用 | 模式、候选、符号页、Shift/Caps 不串场 |
| M09 | 按住退格时切换字段 | 新字段不会继续被删除 |
| M10 | 四类密码字段 | 无候选、无明文 composing、无学习 |
| M11 | `NO_PERSONALIZED_LEARNING` 字段 | 可输入，但用户词频不变化 |
| M12 | number/phone/datetime/email/URI | 只输出适合字段的字符，无中文候选 |
| M13 | `TYPE_NULL` editor | 可输入、删除、回车，不崩溃 |
| M14 | `A😀B` 光标在 emoji 后退格 | 结果为 `AB` |
| M15 | 物理 Ctrl+A/C/V 与 Alt/Meta | 快捷键不被吞 |
| M16 | Light/Dark Main/Settings | 所有文字、状态和输入框可读 |
| M17 | TalkBack 设置页 | 开关名称和状态完整，行点击只切换一次 |
| M18 | TalkBack 候选按钮 | 正确播报展开/收起，触控范围 >= 48dp |
| M19 | 横屏/分屏 | 空格和确认键始终可见 |
| M20 | 清词频后等待并重启 IME | 排序立即重置且旧数据不复活 |
| M21 | 系统输入法设置页点击齿轮 | 能打开 `SettingsActivity` |

## 13. 推荐提交/交付顺序

即使当前没有 Git，也请按以下逻辑分批实施和汇报，便于定位回归：

1. 测试接口与引擎单测。
2. `matchedLength`、模糊映射、全局 Top-K、搜索上限。
3. composing 提交/取消语义。
4. 字段类型、生命周期、Unicode 删除、硬件键。
5. 用户词频共享实例、清除屏障和确认对话框。
6. 暗色模式、设置项和候选按钮无障碍。
7. Manifest、备份、图标和文档清理。

每批交付必须说明：

- 修改了哪些文件。
- 解决了哪些编号问题。
- 运行了哪些命令，结果如何。
- 手工矩阵中哪些已验证，哪些因无设备未验证。
- 是否仍存在已知风险。

## 14. 完成定义

只有同时满足以下条件才可称为“修复完成”：

- P0/P1 输入正确性问题均已修复。
- 密码和禁止个性化学习字段不会被学习。
- 用户词频清除后不会复活。
- 自动化测试实际运行并通过。
- Lint 0 errors，且无新增 warning。
- Debug APK 成功构建。
- 有设备时完成 M01–M21；无设备时明确标记未测试，不能伪报通过。
- 最终实现没有用 `finishComposingText()` 代替删除 composing，也没有用 Unicode 字符冒充 UI 图标。
