package cn.xinxinxiangying.app;

/**
 * 第二课堂学分的「最低~最高」要求。
 *
 * 学校「第二课堂学分情况」页只列已得分（讲座报告、主题教育：1.65…），不给要求，
 * 所以这张表按学校学分认定办法整理；规则调整时只改这里，不动界面。
 */
public final class DektRules {
    private DektRules() {}

    /** 名称 → 要求；单值表示最低分，区间表示「最低~最高」。 */
    private static final String[][] TABLE = {
        {"德育", "3.00"},
        {"讲座报告、主题教育", "1.80"},
        {"讲座报告", "1.80"},
        {"主题教育", "1.80"},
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

    /** 按名称取要求：先精确匹配，再按包含匹配；没有规则返回空串（界面只显示已获）。 */
    public static String requirement(String name) {
        if (name == null || name.isEmpty()) return "";
        for (String[] row : TABLE) if (row[0].equals(name)) return row[1];
        for (String[] row : TABLE) {
            if (name.contains(row[0]) || row[0].contains(name)) return row[1];
        }
        return "";
    }
}
