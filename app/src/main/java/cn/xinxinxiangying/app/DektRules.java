package cn.xinxinxiangying.app;

/**
 * 第二课堂学分的「最低~最高」要求。
 *
 * 学校「第二课堂学分情况」页只列已得分（讲座报告、主题教育：1.65…），不给要求，
 * 因此这里提供已知类别的显示兜底；实际页面给出的要求优先。
 */
public final class DektRules {
    private DektRules() {}

    /** 名称 → 要求；单值表示最低分，区间表示「最低~最高」。 */
    private static final String[][] TABLE = {
        {"德育", "3.00"},
        {"讲座报告、主题教育", "1.80"},
        {"安全教育", "0.20"},
        {"志愿公益", "1.00"},
        {"劳育", "3.00"},
        {"三创活动", "1.50~3.00"},
        {"社会实践", "1.00~3.00"},
        {"校园文明", "0.00~3.00"},
        {"劳动教育实践", "0.00~3.00"},
        {"美育", "1.00"},
        {"健康教育", "1.00"},
    };

    /** 联合项的要求只适用于联合项，避免将总分重复算给两个小项。 */
    public static String requirement(String name) {
        if (name == null) return "";
        String category = name.replaceAll("[\\s\\u3000]+", "");
        for (String[] row : TABLE) {
            if (row[0].equals(category)) return row[1];
        }
        return "";
    }
}
