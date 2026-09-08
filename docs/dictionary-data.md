# 离线汉字补充词库

`app/src/main/assets/dict/pinyin_dict.txt` 保留原有的 2,607 条高频字词。输入法同时加载 `unihan_chars.txt`，补足通用汉字、姓名用字和扩展汉字。两个数据源按规范化拼音和文字去重，保留较高词频；补充数据的词频都小于原词库最低的 100。

补充字库使用官方 [Unicode 17.0.0 Unihan.zip](https://www.unicode.org/Public/17.0.0/ucd/Unihan.zip)，文件日期为 2025-07-24。它提供汉字的读音和有限的字频，不包含大规模整词或语言模型。

## 采用的字段

| 字段 | 源数据字符数 | 用途 |
| --- | ---: | --- |
| `kMandarin` | 44,348 | 普通话主读音；保留简体中文和繁体中文记录的读音，基础词频 1。 |
| `kTGHZ2013` | 8,105 | 《通用规范汉字字典》读音，覆盖全部 8,105 个规范字及其多音，基础词频 40。 |
| `kXHC1983` | 11,072 | 《现代汉语词典》中的读音，补充常用多音，基础词频 20。 |
| `kHanyuPinlu` | 3,799 | 仅对上述字段已经收录的读音调整字频，不单独增加儿化后缀等读音。 |

字频提升采用 `60 + min(39, floor(log2(频次 + 1)))`。同一字的同一拼音取最高值。`en 嗯` 也是官方 `kMandarin` 中的读音，额外固定为 80，保留常见键盘输入习惯。最终补充数据的词频范围为 1–80，原有高频词和对应单字的权重保持原值。

去掉声调和音符前先把 `ü` 转换成 `v`，使用 `lv/nv/lve/nve`；输入侧仍兼容 `lue/nue`。生成器要求每个拼音都存在于 `PinyinSyllables`，避免字库收录了字却无法在九宫格音节栏选择。Unicode 的非 BMP 汉字保留完整码点。

## 固定统计与校验

| 项目 | 数量 |
| --- | ---: |
| 不同汉字 | 44,357 |
| 不同拼音、汉字对 | 45,234 |
| 规范汉字 | 8,105 / 8,105 |
| 非 BMP 汉字 | 17,645 |
| 不同拼音音节 | 423 |
| 补充字库 UTF-8 字节数 | 486,270 |

- 官方压缩包 SHA-256：`f7a48b2b545acfaa77b2d607ae28747404ce02baefee16396c5d2d7a8ef34b5e`
- `Unihan_Readings.txt` SHA-256：`575e69c9ad85a4737a889a4f94cbd987042a90a1a6cc16dd3f4ed995c715b17c`
- 生成字库 SHA-256：`3b1436160ee06cf4222b3798ffa0bdd230647b4eb631b5bb54b34abb2b423db0`

机器可读的来源、字段、统计、全部音节和生成文件摘要见 [dictionary-sources.json](dictionary-sources.json)。`.gitattributes` 固定生成文件为 LF，避免 Windows 换行转换破坏摘要。

## 重新生成

只需 Python 3.10 或更新版本，使用标准库。网络仅用于手动生成，输入法和单元测试都使用本地打包数据。

```sh
python tools/generate_unihan_dict.py
```

也可以先下载同一版本的官方压缩包，再离线生成或校验：

```sh
python tools/generate_unihan_dict.py --unihan-zip /path/to/Unihan.zip
python tools/generate_unihan_dict.py --unihan-zip /path/to/Unihan.zip --check
```

生成器先验证官方压缩包及读音文件的 SHA-256，再生成补充字库、来源清单、打包许可证，以及测试使用的 8,105 字完整清单。`--check` 仅逐字节比较生成结果，不修改文件。更新 Unicode 版本时，需要同时审核源摘要、音节差集、字段统计和回归测试。

`PinyinDictionaryTest` 检查规范字全覆盖、每条补充读音的单字和九宫格索引可达性、常用字、姓名字、多音字及原有词频。规范字清单来自官方 `kTGHZ2013` 字段，没有用手挑示例代替覆盖检查。

## 授权

数据版权为 © 2025 Unicode®, Inc.，遵循 [Unicode License V3](https://www.unicode.org/license.txt)。完整版权及许可文本保存在 [licenses/Unicode-3.0.txt](licenses/Unicode-3.0.txt)，并复制到 `app/src/main/assets/dict/UNICODE-LICENSE.txt` 随 APK 一起分发。生成数据的头部也保留来源、版权和许可提示。
