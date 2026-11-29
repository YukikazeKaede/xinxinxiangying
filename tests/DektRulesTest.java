import cn.xinxinxiangying.app.DektRules;

/** 验证兜底规则只适用于明确定义的类别。 */
public final class DektRulesTest {
    private static void check(String name, String expected) {
        if (!expected.equals(DektRules.requirement(name))) {
            throw new AssertionError("学分要求匹配错误：" + name);
        }
    }

    public static void main(String[] args) {
        check("讲座报告、 主题教育", "1.80");
        check("讲座报告", "");
        check("主题教育", "");
        check("教育", "");
        check("非校园文明项目", "");
        check("校园文明", "0.00~3.00");
        System.out.println("学分规则 6 项检查通过");
    }
}
