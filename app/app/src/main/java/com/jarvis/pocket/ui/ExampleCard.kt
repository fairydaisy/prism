package com.jarvis.pocket.ui

import org.json.JSONArray
import org.json.JSONObject

/**
 * 新用户第一眼看的示例卡片：不配 Key、不写历史、不连模型，也能看到完整效果。
 * 内容是一篇典型的“卖课”话术，方便用户理解五维分、红旗和三个追问。
 */
object ExampleCard {

    const val TITLE = "《月薪 5000 也能存下 10 万？照着做就行》"
    const val SOURCE = "示例 · 某公众号文章"
    const val TEXT = "月薪5000也能存下10万？只要照着这3步做。很多人一辈子存不下钱，就是因为不懂复利。" +
        "我身边所有人都在用这个方法，3年就攒够了首付。现在报名我的理财课，前50名只要99元，" +
        "还送价值2999元的资料包。仅剩3个名额，错过再等一年！"

    fun card(): JSONObject {
        val scores = JSONObject()
            .put("A", 50)
            .put("B", 25)
            .put("C", 50)
            .put("D", 50)
            .put("E", 25)
        val flags = JSONArray().put("紧迫稀缺").put("社会认同堆砌").put("绝对化断言")
        val sections = JSONObject()
            .put(
                "nutrition",
                "快餐里的辣条：有主张（存钱方法），但全是话术，没有一条能验证的信息。"
            )
            .put(
                "skeleton",
                "前提：存不下钱是因为不懂复利。推理：照这 3 步做就能 3 年攒够首付。结论：报名课程。" +
                    "中间缺了收入、支出、利率这些关键环节。"
            )
            .put(
                "evidence",
                "没有任何数据来源、样本或计算过程；“我身边所有人”是孤例，不能当证据。"
            )
            .put(
                "rhetoric",
                "它用了：① 无源权威（“我身边所有人”）② 绝对化断言（“一辈子”“只要照着做”）" +
                    "③ 紧迫稀缺（“前50名”“仅剩3个名额，错过再等一年”）。"
            )
            .put("intent", "让你现在就掏 99 元报名，下单前先用紧迫感替你省掉思考。")
            .put(
                "rebuttal",
                "如果方法真能 3 年攒够首付，作者为什么不把 3 步直接写出来，而要卖 99 元的课？"
            )
            .put(
                "questions",
                JSONArray()
                    .put("它说“3 年攒够首付”，首付按多少算、每月存多少？")
                    .put("“照着做就行”的具体步骤里，有没有一项需要你多赚钱？")
                    .put("这门课能不能先看大纲再决定？")
            )
        return JSONObject()
            .put("oneLine", "它没教你存钱，它想让你花 99 元买一个“我能存下钱”的感觉。")
            .put("scores", scores)
            .put("flags", flags)
            .put("sections", sections)
            .put("action", "关掉页面，用 10 分钟算一笔自己的账：月收入 − 固定支出 = 每月最多能存多少。算不出来之前，不买任何理财课。")
            .put("total", 34)
            .put("grade", "垃圾食品")
            .put("demo", true)
    }
}
