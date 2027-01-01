package org.rhythmeta.rhymes

// Old maimai bundles and CHUNITHM dictionaries are cached independently.
// Only correct known translations of the matching Japanese character.
private class NameFix(val original: String, val old: String, val replacement: String)

private val fixes = mapOf(
    "zh-Hans" to listOf(
        NameFix("しゃま", "莎玛", "夏玛"),
        NameFix("ずんだもん", "兹恩达蒙", "俊达萌"),
        NameFix("ずんだもん", "兹达萌", "俊达萌"),
        NameFix("ずんだもん", "毛豆泥", "俊达萌"),
        NameFix("ちびみるく", "小牛奶", "小咪璐库"),
        NameFix("でらっくま", "德拉克熊", "迪拉熊"),
        NameFix("でらっくま", "德拉熊", "迪拉熊"),
        NameFix("でらっくま", "松弛熊", "迪拉熊"),
        NameFix("みるく", "米尔克", "咪璐库"),
        NameFix("シフォン", "希冯", "戚风"),
        NameFix("シフォン", "希风", "戚风"),
        NameFix("シフォン", "雪纺", "戚风"),
        NameFix("ソルト", "索尔特", "纱露朵"),
        NameFix("ミカの騎士", "米卡的骑士", "美香的骑士"),
        NameFix("星咲", "星咲 朱莉", "星咲明里"),
        NameFix("星咲", "星咲朱莉", "星咲明里"),
        NameFix("星咲", "星咲 灯", "星咲明里"),
        NameFix("東北ずん子", "东北毛豆泥", "东北俊子"),
        NameFix("東雲 つむぎ", "东云 䌷", "东云纺"),
        NameFix("柏木 咲姫", "柏木 咲姫", "柏木咲姬"),
        NameFix("百合咲 ミカ", "百合咲米卡", "百合咲美香"),
        NameFix("百合咲ミカ", "百合咲米卡", "百合咲美香"),
        NameFix("花里 みのり", "花里 实乃里", "花里实乃理"),
    ),
    "zh-Hant" to listOf(
        NameFix("ずんだもん", "茲恩達蒙", "俊達萌"),
        NameFix("ずんだもん", "茲達萌", "俊達萌"),
        NameFix("ずんだもん", "豆打萌", "俊達萌"),
        NameFix("でらっくま", "德拉熊", "迪拉熊"),
        NameFix("でらっくま", "豪華熊", "迪拉熊"),
        NameFix("みるく", "米爾克", "咪璐庫"),
        NameFix("みるく", "牛奶", "咪璐庫"),
        NameFix("ゆっくり霊夢", "油库里灵梦·魔理沙", "油庫里靈夢·魔理沙"),
        NameFix("シフォン", "希馮", "戚風"),
        NameFix("ソルト", "索爾特", "紗露朵"),
        NameFix("ミカの騎士", "米卡的騎士", "美香的騎士"),
        NameFix("博麗", "博麗 霊夢", "博麗靈夢"),
        NameFix("星咲", "星咲朱莉", "星咲明里"),
        NameFix("東雲 つむぎ", "東雲紬", "東雲紡"),
        NameFix("東雲 つむぎ", "东云䌷", "東雲紡"),
        NameFix("百合咲 ミカ", "百合咲米卡", "百合咲美香"),
        NameFix("百合咲ミカ", "百合咲米卡", "百合咲美香"),
        NameFix("皇城", "皇城刹那", "皇城剎那"),
    ),
    "en" to listOf(
        NameFix("九條 楓", "Kujou Kaede", "Kujo Kaede"),
        NameFix("井之原 小星", "Inohara Koyuki", "Inohara Koboshi"),
        NameFix("博麗", "Bugrei", "Hakurei"),
        NameFix("宵崎 奏", "Yoizaki Kanade", "Yoisaki Kanade"),
        NameFix("小仏 凪", "Kobutsu Nagi", "Kobotoke Nagi"),
        NameFix("小仏 凪", "Nagi Kobutsu", "Kobotoke Nagi"),
        NameFix("御形", "Aliciana Mikata", "Ogata Aliciana"),
        NameFix("御形", "Mikata Aliciana", "Ogata Aliciana"),
        NameFix("御形", "Mikata Alicia", "Ogata Aliciana"),
        NameFix("御形は", "Mikata", "Ogata"),
        NameFix("日野森", "Hinozumi", "Hinomori"),
        NameFix("明坂 芹菜", "Serina Akasaka", "Akesaka Serina"),
        NameFix("月鈴 白奈", "Shirana Tsukisuzu", "Tsukisuzu Shirona"),
        NameFix("月鈴 白奈", "Tsukisuzu Shiro", "Tsukisuzu Shirona"),
        NameFix("村野 さやか", "Murasame", "Murano Sayaka"),
        NameFix("火焔猫 燐", "Enma Kagura", "Kaenbyou Rin"),
        NameFix("物部 布都", "Mononobe Futsu", "Mononobe no Futo"),
        NameFix("百合咲", "Yurizaki Mika", "Yurisaki Mika"),
        NameFix("皇城", "Koujou Setsuna", "Sumeragi Setsuna"),
        NameFix("皇城", "Kojo Setsuna", "Sumeragi Setsuna"),
        NameFix("皇城", "Kōjō Setsuna", "Sumeragi Setsuna"),
        NameFix("皇城", "Kjo Setsuna", "Sumeragi Setsuna"),
        NameFix("紅 美鈴", "Kurenai Misuzu", "Hong Meiling"),
        NameFix("結城 莉玖", "Yuki Riku", "Yuuki Riku"),
        NameFix("花里 みのり", "Hanazato Minori", "Hanasato Minori"),
        NameFix("藤島 慈", "Fujishima Itsuki", "Fujishima Megumi"),
        NameFix("西館 ハク", "Nishidate Bug", "Nishidate Haku"),
        NameFix("豊聡耳 神子", "Toyotomi no Mikoto", "Toyosatomimi no Miko"),
        NameFix("赤城 みりあ", "Akasaka Miria", "Akagi Miria"),
        NameFix("逢坂 茜", "Aisaka Akane", "Ousaka Akane"),
        NameFix("逢坂 茜", "Osaka Akane", "Ousaka Akane"),
    ),
)

internal fun String.correctNames(source: String?, language: String): String {
    if (source.isNullOrBlank() || "レインボーシフォン" in source) return this
    val rules = fixes[language] ?: return this
    var result = this
    for (rule in rules) {
        if (rule.original in source && rule.old in result && rule.replacement !in result) {
            result = result.replace(rule.old, rule.replacement)
        }
    }
    return result
}

internal fun Collectible.correctMaiNames() {
    if (translations.isEmpty()) return
    val corrected = translations.mapValues { (language, value) ->
        value.copy(
            name = value.name?.correctNames(name, language),
            condition = value.condition?.correctNames(condition, language),
            description = value.description?.correctNames(description, language),
        )
    }
    if (corrected != translations) applyLocalTranslations(corrected)
}
