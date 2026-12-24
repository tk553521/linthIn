# 林拼音输入法 (Linth Pinyin IME)

一款面向 Android 的原生离线拼音输入法，提供全拼、九宫格、整句组词和常用编辑工具。通过首页完成启用和试用，在四类偏好设置中调整外观、输入习惯、常用语与隐私。

## 输入与编辑

| 功能 | 当前实现 |
| --- | --- |
| 26 键全拼 | 连续输入拼音、自动音节切分、词语候选与整句组词；完整拼音的同音字优先于未输入完的预测词 |
| 九宫格拼音 | T9 数字序列解码、音节选择、词语与整句候选；布局可从工具面板或设置切换 |
| 候选词 | 横向候选栏和展开网格均支持滚动加载更多，每页 60 项；选择前缀词后保留剩余拼音和九宫格音节选择 |
| 基础汉字 | 内置 Unicode Unihan 44,357 字补充库，覆盖全部 8,105 个通用规范汉字；支持常见多音字和姓名用字 |
| 空格与回车 | 空格可选择首选词；有组合文本时回车提交原始输入，无组合文本时按输入框要求执行搜索、发送、下一项、完成或换行 |
| 中英与大小写 | 中英切换、单次 Shift、大写锁定；中英文标点随模式变化 |
| 数字与符号 | 独立数字键盘、电话键盘、两页符号；字母键盘可开启独立数字行 |
| 数字长按 | 全键盘首行 `q`–`p` 长按输入 `1`–`0`；九宫格长按数字键直接输入数字，逗号键长按输入 `1`，空格长按输入 `0` |
| 宽空格与光标 | 全键盘为常用空格键留出更大区域；在空格上左右滑动移动光标 |
| 删除 | 先删除组合拼音，再删除已输入文本；长按连续删除，按 Unicode 码点处理已输入文本 |
| 键盘工具栏 | 进入布局工具、当前剪贴板、常用语、文本编辑，也可直接收起键盘 |
| 文本编辑 | 全选、复制、剪切、粘贴及左右移动光标 |
| 本地学习 | 根据候选选择调整词频，记忆已输入的整句；支持清除学习记录 |
| 模糊拼音 | 可开启 zh/z、ch/c、sh/s、n/l、an/ang 等模糊音匹配 |
| 输入框适配 | 按数字、电话、密码、邮件和网址等字段选择布局、输入方式和隐私规则 |

剪贴板面板仅显示当前复制的文字，不保存剪贴板历史。工具面板与展开候选占用键盘区域，关闭后返回原来的键盘布局。

`ü` 可用键盘上的 `v` 输入，例如 `nv` → 女、`lv` → 吕、`lve` → 略、`nve` → 虐；也兼容 `lue/nue`。同音字较多时，继续滚动候选栏或展开后的网格可查看后续候选。邮件主题与普通文本框一样支持中文输入。

## 首页与偏好设置

首页区分“未启用”“已启用但未选中”“正在使用”三种状态，提供系统启用入口、输入法选择入口、键盘预览和设置快捷入口。试用区可以切换文字、数字、搜索、密码四种输入框；切换类型时会清空试用内容。

| 设置分类 | 可调整内容 |
| --- | --- |
| 外观 | 跟随系统 / 浅色 / 深色主题；键盘高度 80%–120% 与恢复标准；独立数字行；外观预览 |
| 输入 | 全键盘 / 九宫格；按键振动与音效；空格选择首选词；拼音组合显示；模糊拼音 |
| 常用语 | 添加、编辑、删除本地常用语；从键盘直接插入；清除个人词频和自动记忆的整句 |
| 隐私 | 无痕模式；剪贴板建议开关；本地处理和密码输入规则说明 |

设置即时保存。常用语最多保存 30 条，每条最多 200 个字符；空白、重复和超长内容会显示校验提示。手动保存的常用语与自动学习记录独立，清除学习记录会保留常用语。

## 离线与隐私

- 拼音转换、候选排序和词频学习均在本机完成，不需要账号，不申请 `INTERNET` 或通讯录权限。
- 输入法服务由系统通过 `BIND_INPUT_METHOD` 权限绑定；主题、输入偏好、常用语和学习记录保存在应用本地数据中，应用关闭系统备份并配置数据排除规则。
- 无痕模式暂停新的词频和整句学习，同时停止自动读取和显示剪贴板建议。已有常用语仍可使用，主动打开剪贴板面板仍可查看当前内容；退出无痕后恢复原来的剪贴板建议偏好。
- 密码字段不参与学习，不展示剪贴板内容或常用语，并限制输入法内的复制、剪切和粘贴。应用请求“禁止个性化学习”的字段同样停止学习。

当前未实现语音输入、云联想、账号同步、手写输入、滑行输入或双拼。九宫格、当前剪贴板和明暗主题已包含在本版本中；主题功能为明暗外观设置，不包含在线皮肤商店。

## 环境要求

- Android Studio Hedgehog (2023.1) 或更新版本
- JDK 17；命令行构建时将 `JAVA_HOME` 指向 JDK 17
- Android SDK Platform 34、Build-Tools 34.0.0
- 真机或模拟器 API 24 及以上
- 项目使用 Gradle Wrapper 8.2、Android Gradle Plugin 8.2.2 和 Kotlin 1.9.22

通过 Android Studio 的 SDK Manager 安装 SDK，并确认 `local.properties` 中的 `sdk.dir` 指向本机 SDK。首次构建需要下载 Gradle 和构建依赖；安装后的输入法可离线使用。

## 打开与运行

1. 用 Android Studio 打开仓库根目录，等待 Gradle 同步。
2. 启动模拟器，或连接已开启 USB 调试的测试设备。
3. 运行 `app`，安装并打开“林拼音输入法”。
4. 在首页点击“启用输入法”，在系统设置中启用林拼音；返回首页选择林拼音为当前输入法。
5. 点击“试试手感”或“开始输入”，输入 `nihao`、`zhongguo`，也可切换试用区的输入框类型。

Windows / PowerShell 构建命令：

```powershell
.\gradlew.bat :app:assembleDebug
.\gradlew.bat :app:testDebugUnitTest :app:lintDebug
```

在 macOS / Linux 上使用 `./gradlew` 执行相同任务。Debug APK 输出到 `app/build/outputs/apk/debug/app-debug.apk`。

单元测试使用 JUnit 和 Robolectric，覆盖输入引擎、词库、T9、学习、剪贴板，以及键位、手势、输入框策略和偏好存储。测试数量和结果以当次报告为准：

- 单元测试：`app/build/reports/tests/testDebugUnitTest/index.html`
- Android Lint：`app/build/reports/lint-results-debug.html`
- 界面验收与运行证据：[docs/ui-verification.md](docs/ui-verification.md)
- 输入正确性审核与本轮验证：[docs/input-correctness-review.md](docs/input-correctness-review.md)

`test/ime_device_test.sh` 是已有的设备回归辅助脚本，包含安装和输入法切换操作，主要打印状态而非自动断言；新版界面的验证应结合验收清单完成。

## 项目结构

```text
app/src/main/
├── java/com/linthin/pinyinime/
│   ├── LinthApplication.kt              # 启动时应用明暗主题
│   ├── PinyinImeService.kt              # 输入会话、候选、工具与隐私控制
│   ├── engine/
│   │   ├── PinyinEngine.kt              # 全拼 / T9 解码和候选排序
│   │   ├── PinyinDictionary.kt          # 加载离线词库
│   │   ├── PinyinIndex.kt               # 拼音与数字索引
│   │   ├── SentenceComposer.kt          # 整句组词
│   │   ├── T9Map.kt / T9SyllableIndex.kt # 九键映射与音节索引
│   │   ├── FuzzyPinyin.kt               # 模糊音匹配
│   │   ├── UserDictionary.kt            # 个人词频
│   │   ├── UserPhrases.kt               # 自动学习的整句
│   │   └── ClipboardCore.kt             # 剪贴板建议与去重规则
│   ├── keyboard/
│   │   ├── KeyboardView.kt              # 自绘按键、长按、光标手势与无障碍节点
│   │   ├── KeyDef.kt                    # 全键盘、九宫格、数字和符号布局
│   │   ├── CandidateAdapter.kt          # 候选列表与网格
│   │   ├── EditorFieldPolicy.kt         # 输入框类型、动作键与隐私策略
│   │   └── ImeToolPanel.kt              # 布局、剪贴板、常用语和编辑面板
│   ├── prefs/ImePrefs.kt                # 偏好和手动常用语存储
│   └── ui/
│       ├── MainActivity.kt / HomeScreen.kt
│       ├── AppUi.kt                    # 应用界面基础样式与组件
│       ├── SettingsActivity.kt         # 四类偏好设置
│       └── settings/                   # 设置组件和键盘外观预览
├── assets/dict/pinyin_dict.txt          # 原有高频字词
├── assets/dict/unihan_chars.txt         # Unicode 汉字补充库
└── res/                                # 明暗主题、布局、文案和 Lucide 矢量图标
```

## 词库格式

高频字词位于 `app/src/main/assets/dict/pinyin_dict.txt`，每行格式为：

```text
pinyin 词语 词频
nihao 你好 9000
```

以 `#` 或 `//` 开头的行为注释。可追加词条后重新构建安装。

输入法同时加载 `unihan_chars.txt`，按规范化拼音和文字去重，保留较高词频。补充字库来自固定版本的 Unicode 17.0.0；生成脚本、字段选择、覆盖统计、摘要校验及授权见 [docs/dictionary-data.md](docs/dictionary-data.md)。补充数据包含汉字读音，词组预测仍使用高频词库、整句组词和本地学习。

## License

本项目原创代码采用 [MITNC-1.0](./LICENSE) 许可。Lucide 图标的第三方授权见 [docs/licenses/Lucide.txt](docs/licenses/Lucide.txt)。Unicode 补充字库遵循 [Unicode License V3](docs/licenses/Unicode-3.0.txt)，许可证也随 APK 打包。
