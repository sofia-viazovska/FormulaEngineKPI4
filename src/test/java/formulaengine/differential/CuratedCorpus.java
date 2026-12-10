package formulaengine.differential;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** D-01: вручну підібрані формули — по кілька на кожну функцію й оператор, з межовими випадками. */
final class CuratedCorpus {

    private CuratedCorpus() {
    }

    static Scenario scenario() {
        Map<String, String> data = new LinkedHashMap<>();
        String[][] grid = {
                {"1", "apple", "10"},
                {"2", "Banana", "20"},
                {"3", "apple", "text"},
                {"-4", "", "30"},
                {"0.5", "x y", "-1.5"},
                {"10", "10 apples", ""}};
        for (int row = 0; row < grid.length; row++) {
            for (int column = 0; column < 3; column++) {
                if (!grid[row][column].isEmpty()) {
                    data.put("ABC".charAt(column) + String.valueOf(row + 1), grid[row][column]);
                }
            }
        }
        return new Scenario("C0", data, FORMULAS, EXPECTED);
    }

    /**
     * D-04: клітинки всіх видів — число, текст, порожня клітинка, порожній текст, логічне значення, помилка — у стовпці A
     * (A1..A8) і ті самі, перемішані, у B. Кожна функція береться над кожним видом окремо й над діапазоном, тож розбіжність
     * у обробці виду клітинки видно за назвою функції.
     */
    static Scenario kindsScenario() {
        Map<String, String> data = new LinkedHashMap<>();
        String[] kinds = {"5", "text", null, "=\"\"", "=TRUE()", "=FALSE()", "=1/0", "-2.5"};
        for (int row = 0; row < kinds.length; row++) {
            if (kinds[row] != null) {
                data.put("A" + (row + 1), kinds[row]);
                data.put("B" + (kinds.length - row), kinds[row]);
            }
            data.put("C" + (row + 1), String.valueOf(row + 1));
        }
        List<String> formulas = new java.util.ArrayList<>();
        String[] single = {"SUM(%s)", "SUM(%s;1)", "AVERAGE(%s;1)", "MIN(%s;5)", "MAX(%s;-5)", "COUNT(%s)", "COUNTA(%s)", "PRODUCT(%s;2)",
                "MEDIAN(%s;5)", "ABS(%s)", "INT(%s)", "SQRT(%s)", "ROUND(%s;0)", "ROUNDUP(%s;0)", "ROUNDDOWN(%s;0)", "MOD(%s;3)", "LEN(%s)",
                "LEFT(%s;1)", "RIGHT(%s;1)", "MID(%s;1;2)", "UPPER(%s)", "LOWER(%s)", "TRIM(%s)", "REPT(%s;2)", "FIND(\"x\";%s)",
                "SUBSTITUTE(%s;\"e\";\"y\")", "EXACT(%s;\"text\")", "%s&\"!\"", "%s+1", "-%s", "%s=0", "%s=\"\"", "%s=TRUE()",
                "%s<1", "IF(%s;1;2)", "AND(%s)", "OR(%s)", "ISBLANK(%s)", "ISERROR(%s)", "VLOOKUP(%s;[.A1:.C8];3;FALSE())",
                "MATCH(%s;[.A1:.A8];0)", "COUNTIF([.A1:.A8];%s)", "SUMIF([.A1:.A8];%s;[.C1:.C8])", "AVERAGEIF([.A1:.A8];%s;[.C1:.C8])",
                "RANK(%s;[.C1:.C8])", "LARGE([.A1:.A8];%s)", "INDEX([.C1:.C8];%s)", "SUM(INDEX([.A1:.A8];ROW_))",
                "LARGE([.C1:.C8];%s)", "SMALL([.C1:.C8];%s)", "DATE(%s;1;1)", "DATE(2000;%s;1)", "DATE(2000;1;%s)", "SUMPRODUCT(%s)",
                "SUMPRODUCT(%s;[.C1])", "FALSE()&%s", "SUMIF(%s;1)", "AVERAGEIF(%s;1)", "COUNTIF(%s;1)", "MIN(%s)", "MAX(%s)"};
        for (int row = 1; row <= kinds.length; row++) {
            for (String pattern : single) {
                formulas.add("=" + pattern.replace("ROW_", String.valueOf(row)).replace("%s", "[.A" + row + "]"));
            }
        }
        String[] ranges = {"SUM", "AVERAGE", "MIN", "MAX", "COUNT", "COUNTA", "PRODUCT", "MEDIAN"};
        for (String function : ranges) {
            formulas.add("=" + function + "([.A1:.A8])");
            formulas.add("=" + function + "([.B1:.B8])");
        }
        for (String criterion : new String[] {"\">0\"", "\"<>\"", "\"\"", "\"=\"", "\"text\"", "1", "TRUE()", "\"<>text\""}) {
            formulas.add("=COUNTIF([.A1:.A8];" + criterion + ")");
            formulas.add("=SUMIF([.A1:.A8];" + criterion + ";[.C1:.C8])");
            formulas.add("=AVERAGEIF([.A1:.A8];" + criterion + ";[.C1:.C8])");
        }
        formulas.add("=SUMPRODUCT([.A1:.A8];[.C1:.C8])");
        formulas.add("=LARGE([.A1:.A8];1)");
        formulas.add("=SMALL([.A1:.A8];1)");
        formulas.add("=RANK(5;[.A1:.A8])");
        formulas.add("=MATCH(\"text\";[.A1:.A8];0)");
        // логічні клітинки в діапазоні сум: ми їх пропускаємо (як усі агрегати, DEV-57), LibreOffice читає як 1/0
        formulas.add("=SUMIF([.C1:.C8];\"<=4\";[.A1:.A8])");
        formulas.add("=AVERAGEIF([.C1:.C8];\">0\";[.A1:.A8])");
        formulas.add("=SUMIF([.A1:.A8];\"<=2.5\")");
        // текст, що не читається як число, і помилка-значення в одній формулі: ми повертаємо помилку лівого операнда (DEV-39), LibreOffice — правого
        for (String operator : new String[] {"+", "-", "*", "/", "^"}) {
            formulas.add("=[.A2]" + operator + "[.A7]");
            formulas.add("=[.A7]" + operator + "[.A2]");
        }
        // два джерела помилок у одній формулі: ми повертаємо ту, що зліва (діапазон з #DIV/0!), LibreOffice перевіряє номер k першим
        Map<String, String> expected = new LinkedHashMap<>();
        for (int row = 1; row <= kinds.length; row++) {
            expected.put("=LARGE([.A1:.A8];[.A" + row + "])", "DEV-39");
        }
        for (int row : new int[] {3, 6, 8}) { // k = 0, FALSE, -2.5: поза діапазоном, а не помилка типу (DEV-54)
            expected.put("=LARGE([.C1:.C8];[.A" + row + "])", "DEV-54");
            expected.put("=SMALL([.C1:.C8];[.A" + row + "])", "DEV-54");
        }
        for (int row : new int[] {1, 3, 5, 6}) { // рік 5, 0, TRUE (1), FALSE (0): двозначний рік LibreOffice, ми беремо буквально (DEV-62)
            expected.put("=DATE([.A" + row + "];1;1)", "DEV-62");
        }
        for (int row : new int[] {1, 2, 3, 4, 5, 6, 8}) { // FALSE() у LibreOffice — число 0 (DEV-41)
            expected.put("=FALSE()&[.A" + row + "]", "DEV-41");
        }
        for (String operator : new String[] {"+", "-", "*", "/", "^"}) {
            expected.put("=[.A2]" + operator + "[.A7]", "DEV-39");
            expected.put("=[.A7]" + operator + "[.A2]", "DEV-39");
        }
        return new Scenario("K0", data, formulas, expected);
    }

    private static final List<String> FORMULAS = List.of(
                "=SUM([.A1:.A6])", "=SUM([.A1:.C6])", "=SUM([.A:.A])", "=SUM(1;2;3)", "=SUM(\"5\";2)", "=SUM(\"x\";2)",
                "=SUM(TRUE();1)", "=SUM([.B1:.B6])", "=SUM(;1)", "=SUM([.A1];[.A2])",
                "=AVERAGE([.A1:.A6])", "=AVERAGE([.B1:.B6])", "=AVERAGE(1;;3)", "=AVERAGE(TRUE();3)",
                "=MIN([.A1:.A6])", "=MAX([.A1:.A6])", "=MIN([.B1:.B6])", "=MAX(\"3\";2)", "=MIN(1;\"abc\")",
                "=COUNT([.A1:.C6])", "=COUNT(1;\"2\";\"x\";TRUE())", "=COUNT([.B1:.B6])",
                "=SUMIF([.A1:.A6];\">1\")", "=SUMIF([.B1:.B6];\"apple\";[.A1:.A6])", "=SUMIF([.A1:.A6];\"<>\";[.C1:.C6])",
                "=SUMIF([.B1:.B6];\"<>apple\";[.A1:.A6])", "=SUMIF([.A1:.A6];2;[.C1:.C6])", "=SUMIF([.A1:.A6];\">=0.5\";[.C1:.C6])",
                "=SUMIF([.B1:.B6];\"\";[.A1:.A6])", "=SUMIF([.B1:.B6];\"=\";[.A1:.A6])",
                "=ABS(-3)", "=ABS(\"-3\")", "=ABS(\"x\")", "=ABS([.A4])", "=ABS(TRUE())", "=ABS([.A1:.A6])",
                "=ROUND(2.5;0)", "=ROUND(-2.5;0)", "=ROUND(1.005;2)", "=ROUND(1234.5678;-2)", "=ROUND(2.675;2)", "=ROUND(0.5;0)",
                "=ROUND(1E15+0.5;0)", "=ROUND(5;1.9)", "=ROUND(5;100)", "=ROUND(\"x\";1)",
                "=MOD(7;3)", "=MOD(-7;3)", "=MOD(7;-3)", "=MOD(7;0)", "=MOD(5.5;2)", "=MOD(-5.5;2)", "=MOD(\"7\";3)",
                "=IF(TRUE();1;2)", "=IF(FALSE();1;2)", "=IF(0;1;2)", "=IF(\"x\";1;2)", "=IF(\"TRUE\";1;2)", "=IF([.A1]>0;\"y\";\"n\")",
                "=IF(FALSE();1)", "=IF(TRUE();;2)", "=IF(1/0;1;2)", "=IF(TRUE();1;1/0)", "=IF([.A4];1;2)",
                "=AND(TRUE();1)", "=AND(TRUE();0)", "=OR(FALSE();0)", "=OR(FALSE();\"x\")", "=AND([.A1:.A3])", "=OR([.B1:.B3])",
                "=AND([.A1:.A6])", "=OR([.A4:.A4])", "=AND(1;1/0)", "=AND(\"TRUE\";1)",
                "=ISERROR(1/0)", "=ISERROR(1)", "=ISERROR([.E1])", "=ISERROR(NOSUCH(1))", "=ISBLANK([.A4])", "=ISBLANK([.A1])", "=ISBLANK([.B4])",
                "=LEFT(\"hello\";2)", "=LEFT(\"hello\")", "=LEFT(\"hello\";0)", "=LEFT(\"hello\";10)", "=LEFT(\"hello\";-1)", "=LEFT(12345;2)",
                "=LEFT([.A4];2)", "=LEFT(\"héllo😀\";6)", "=LEN(\"hello\")", "=LEN(10000000)", "=LEN(\"\")", "=LEN([.A4])", "=LEN(TRUE())",
                "=LEN(0.1+0.2)", "=LEN(1/3)",
                "=VLOOKUP(2;[.A1:.C6];2)", "=VLOOKUP(2;[.A1:.C6];3;FALSE())", "=VLOOKUP(2.5;[.A1:.C6];2)", "=VLOOKUP(2.5;[.A1:.C6];2;FALSE())",
                "=VLOOKUP(\"apple\";[.B1:.C6];2;FALSE())", "=VLOOKUP(\"APPLE\";[.B1:.C6];2;FALSE())", "=VLOOKUP(2;[.A1:.C6];4)",
                "=VLOOKUP(2;[.A1:.C6];0)", "=VLOOKUP(100;[.A1:.C6];1;FALSE())", "=VLOOKUP(\"x\";[.A1:.C6];1;FALSE())",
                "=COUNTIF([.A1:.A6];\">1\")", "=COUNTIF([.A1:.A6];2)", "=COUNTIF([.B1:.B6];\"apple\")", "=COUNTIF([.B1:.B6];\"APPLE\")",
                "=COUNTIF([.A1:.A6];\"<>1\")", "=COUNTIF([.B1:.B6];\"\")", "=COUNTIF([.B1:.B6];\"<>\")", "=COUNTIF([.A1:.A6];0)",
                "=COUNTIF([.B1:.B6];\"a.ple\")", "=COUNTIF([.B1:.B6];\"app*\")", "=COUNTIF([.B1:.B6];\"app?e\")",
                "=COUNTIF([.B1:.B6];\"(apple\")", "=SUMIF([.B1:.B6];\"a.*\";[.C1:.C6])", "=MATCH(\"app*\";[.B1:.B6];0)",
                "=VLOOKUP(\"app?e\";[.B1:.C6];2;FALSE())",
                "=AVERAGEIF([.A1:.A6];\">1\")", "=AVERAGEIF([.A1:.A6];\">1\";[.C1:.C6])", "=AVERAGEIF([.B1:.B6];\"apple\";[.A1:.A6])",
                "=AVERAGEIF([.A1:.A6];\">100\";[.C1:.C6])", "=AVERAGEIF([.B1:.B6];\"<>apple\";[.C1:.C6])",
                "=INDEX([.A1:.C6];2;3)", "=INDEX([.A1:.C6];1;1)", "=INDEX([.A1:.C6];6;3)", "=INDEX([.A1:.C6];7;1)", "=INDEX([.A1:.C6];2)",
                "=INDEX([.A1:.A6];3)", "=INDEX([.A1:.C1];2)", "=INDEX([.A1:.C6];0;1)", "=INDEX([.A1:.C6];1;0)", "=INDEX([.A1:.C6];2.9;1.9)",
                "=MATCH(2;[.A1:.A6])", "=MATCH(2;[.A1:.A6];0)", "=MATCH(2.5;[.A1:.A6])", "=MATCH(2.5;[.A1:.A6];0)", "=MATCH(100;[.A1:.A6])",
                "=MATCH(\"apple\";[.B1:.B6];0)", "=MATCH(\"APPLE\";[.B1:.B6];0)", "=MATCH(\"zzz\";[.B1:.B6];0)", "=MATCH(2;[.A1:.C6];0)",
                "=MATCH(2;[.A1:.A6];-1)", "=MATCH(-100;[.A1:.A6];-1)", "=MATCH(2;[.A1:.A6];2)", "=MATCH(2.5;[.A1:.A6];3)",
                "=MATCH(100;[.A1:.A6];0.5)", "=MATCH(2;[.A1:.A6];-2)", "=MATCH(2.5;[.A1:.A6];-0.5)",
                "=INDEX(5;1)", "=INDEX(5;1;1)", "=INDEX(\"a\";1)", "=MATCH(2;[.A1:.A6];0.9)", "=MATCH(2.5;[.A1:.A6];1.5)", "=MATCH(2.5;[.A1:.A6];-1.5)", "=MATCH(2;[.A1:.A6];-0.9)",
                "=MATCH(2;[.A1:.A6];10)", "=MATCH(2;[.A1:.A6];-3)", "=MATCH(2;[.A1:.A6];1E300)",
                "=LEFT(\"hello\";2147483647)", "=LEFT(\"hello\";2147483648)", "=RIGHT(\"hello\";2147483647)", "=RIGHT(\"hello\";2147483648)",
                "=MID(\"hello\";2;2147483648)", "=MID(\"hello\";2147483648;1)", "=SUBSTITUTE(\"aaa\";\"a\";\"b\";2147483647)",
                "=SUBSTITUTE(\"aaa\";\"a\";\"b\";2147483648)", "=LEFT(\"hello\";1E300)", "=MID(\"hello\";1E300;1)",
                "=RIGHT(\"hello\";2)", "=RIGHT(\"hello\")", "=RIGHT(\"hello\";0)", "=RIGHT(\"hello\";10)", "=RIGHT(\"hello\";-1)", "=RIGHT(12345;2)",
                "=RIGHT([.A4];2)", "=MID(\"hello\";2;3)", "=MID(\"hello\";1;5)", "=MID(\"hello\";4;100)", "=MID(\"hello\";6;2)", "=MID(\"hello\";0;1)",
                "=MID(\"hello\";2;-1)", "=MID(12345;2;2)", "=UPPER(\"abc\")", "=UPPER(\"héllo\")", "=UPPER(1.5)", "=LOWER(\"ABC\")", "=LOWER(\"ÀÉ\")",
                "=UPPER([.A4])", "=LOWER(TRUE())", "=UPPER(TRUE())",
                "=UPPER(\"ß\")", "=LOWER(\"İ\")", "=UPPER(\"ŉ\")", "=UPPER(\"ﬃ\")", "=LOWER(\"ΑΣ\")",
                "=MOD(5;1E-301)", "=MOD(-5;1E-301)", "=MOD(5;1E-310)", "=+(-5)", "=+(0-3)", "=-(-5)",
                "=1E10+1", "=1E10*1E10", "=1E10/3", "=9007199254740992+1", "=9007199254740993-1", "=9007199254740991+2", "=2^53+1", "=2^63", "=2^63+1",
                "=2^64-1", "=9223372036854775807+0", "=9223372036854775807*1", "=-9223372036854775808-1", "=2147483647+1", "=2147483648*2", "=-2147483648-1",
                "=INT(9223372036854775807)", "=INT(1E19)", "=INT(-1E19)", "=INT(9007199254740993)", "=ABS(-9223372036854775808)", "=ROUND(9223372036854775807;0)",
                "=ROUND(1E10;-10)", "=ROUND(1E10+0.5;0)", "=ROUNDUP(9007199254740993;0)", "=ROUNDDOWN(1E19;-18)", "=SQRT(1E10)", "=SQRT(2^63)",
                "=MOD(9223372036854775807;2)", "=MOD(9223372036854775808;2)", "=MOD(-9223372036854775808;3)", "=MOD(9223372036854775807;9223372036854775806)",
                "=MOD(2^63;7)", "=MOD(2^53;3)", "=MOD(2^53+2;3)", "=MOD(1E10;3)", "=MOD(1E10+1;7)", "=MOD(-1E10;7)", "=MOD(7;1E10)", "=MOD(7;2^63)",
                "=LEN(1E10)", "=LEN(2^53)", "=LEN(2^63)", "=LEN(9007199254740993)", "=LEN(0.1+0.2)", "=LEFT(1E10;3)", "=RIGHT(2^53;3)",
                "=LEFT(\"hello\";9223372036854775807)", "=LEFT(\"hello\";9223372036854775808)", "=MID(\"hello\";1;9223372036854775807)",
                "=REPT(\"a\";9223372036854775807)", "=REPT(\"a\";2147483648)", "=REPT(\"\";9223372036854775807)", "=REPT(\"a\";32767)", "=REPT(\"a\";32768)",
                "=LEN(REPT(\"a\";32767))", "=LEN(REPT(\"ab\";16383))", "=LEN(REPT(\"ab\";16384))",
                "=FIND(\"a\";\"abc\";2147483648)", "=FIND(\"a\";\"abc\";9223372036854775807)", "=SUBSTITUTE(\"aaa\";\"a\";\"b\";9223372036854775807)",
                "=LARGE([.A1:.A6];9223372036854775807)", "=SMALL([.A1:.A6];2147483648)", "=INDEX([.A1:.A6];2147483648)", "=INDEX([.A1:.A6];9223372036854775807)",
                "=INDEX([.A1:.A6];1;2147483648)", "=VLOOKUP(2;[.A1:.C6];2147483648)", "=VLOOKUP(2;[.A1:.C6];9223372036854775807)",
                "=RANK(2;[.A1:.A6];9223372036854775807)", "=ROUND(2.5;9223372036854775807)", "=ROUND(2.5;-9223372036854775808)",
                "=SUM(9007199254740992;1;1)", "=SUM(1;9007199254740992;1)", "=SUM(1E308;1E308)", "=SUM(-1E308;-1E308)", "=PRODUCT(2^32;2^32;2^31)",
                "=AVERAGE(9007199254740992;1)", "=MAX(9223372036854775807;9223372036854775806)", "=MIN(-9223372036854775808;-9223372036854775807)",
                "=[.A1]+[.XFD1048576]", "=[.XFD1048576]", "=[.XFD1]+1", "=[.A1048576]+1", "=SUM([.XFD1048576:.XFD1048576])", "=SUM([.XFD1:.XFD1048576])",
                "=COUNTA([.XFD1:.XFD1048576])", "=COUNTA([.A1048576:.XFD1048576])", "=SUM([.A1048576:.A1048576])", "=SUM([.XFD1:.XFD1])", "=COUNTA([.A1:.XFD1])",
                "=INDEX([.XFC1:.XFD1048576];1048576;2)", "=INDEX([.XFC1:.XFD1048576];1048577;1)",
                "=INDEX([.XFC1:.XFD1048576];1;3)", "=MATCH(1;[.A1:.A1048576];0)", "=MATCH(1;[.XFD1:.XFD1048576];0)", "=VLOOKUP(1;[.A1:.XFD2];16384;0)",
                "=VLOOKUP(1;[.A1:.XFD2];16385;0)", "=SUMIF([.A1:.A1048576];1)", "=COUNTIF([.XFC1:.XFD1048576];1)", "=SUMIF([.A1:.A6];1;[.A1048570:.A1048576])",
                "=SUMIF([.A1:.A6];1;[.XFD1048576])",
                "=MOD(3000000000000008;3)", "=MOD(1000000000000001;2)", "=MOD(9007199254740991;7)", "=MOD(1E20;3)", "=MOD(1E308;1E-10)",
                "=PRODUCT([.A1:.A3])", "=PRODUCT(2;3;4)", "=PRODUCT([.A1:.A3];2)", "=MEDIAN([.A1:.A6])", "=MEDIAN(1;2;3;4)", "=MEDIAN(5;1;3)",
                "=LARGE([.A1:.A6];1)", "=LARGE([.A1:.A6];2)", "=LARGE([.A1:.A6];100)", "=LARGE([.A1:.A6];0)", "=SMALL([.A1:.A6];1)",
                "=SMALL([.A1:.A6];2)", "=SMALL([.A1:.A6];100)", "=ROUNDUP(2.1;0)", "=ROUNDUP(-2.1;0)", "=ROUNDUP(1.234;2)", "=ROUNDUP(1201;-2)",
                "=ROUNDDOWN(2.9;0)", "=ROUNDDOWN(-2.9;0)", "=ROUNDDOWN(1.239;2)", "=ROUNDDOWN(1299;-2)",
                "=FIND(\"l\";\"hello\")", "=FIND(\"l\";\"hello\";4)", "=FIND(\"L\";\"hello\")", "=FIND(\"z\";\"hello\")", "=FIND(\"lo\";\"hello\")",
                "=SUBSTITUTE(\"a-b-c\";\"-\";\"+\")", "=SUBSTITUTE(\"a-b-c\";\"-\";\"+\";2)", "=SUBSTITUTE(\"abc\";\"B\";\"x\")", "=SUBSTITUTE(\"aaa\";\"aa\";\"b\")",
                "=SUMPRODUCT([.A1:.A3];[.C1:.C3])", "=SUMPRODUCT([.A1:.A3])", "=SUMPRODUCT([.A1:.A3];[.C1:.C2])", "=RANK(2;[.A1:.A6])",
                "=RANK(2;[.A1:.A6];1)", "=RANK(100;[.A1:.A6])", "=COUNTA([.A1:.C6])", "=COUNTA([.B1:.B6])", "=COUNTA(1;\"x\")",
                "=REPT(\"ab\";3)", "=REPT(\"ab\";0)", "=REPT(\"ab\";-1)", "=INT(2.9)", "=INT(-1.5)", "=INT(5)", "=SQRT(16)", "=SQRT(2)", "=SQRT(-1)",
                "=TRIM(\"  a   b  \")", "=TRIM(\"a b\")", "=EXACT(\"a\";\"a\")", "=EXACT(\"a\";\"A\")", "=EXACT(1;\"1\")",
                "=IF(TRUE();[.D9])&\"\"", "=IF(TRUE();[.D9])", "=ISBLANK(IF(TRUE();[.D9]))", "=INDEX([.D8:.D9];2)&\"\"", "=ISBLANK(INDEX([.D8:.D9];2))",
                "=DATE(2024;2;29)", "=DATE(2023;2;29)", "=DATE(2024;14;1)", "=DATE(2024;0;1)", "=DATE(2024;1;0)", "=DATE(2024;1;-1)",
                "=ROUND(2.675;-0.5)", "=ROUNDUP(2.675;-0.5)", "=ROUNDDOWN(2675;-0.5)", "=ROUND(1234.5;-1.5)", "=ROUNDUP(5;-309)", "=ROUNDUP(5;-308)", "=+\"abc\"", "=+\"5\"", "=0.5^1E15", "=SUM(0.1;0.1;0.1;0.1;0.1;0.1;0.1;0.1;0.1;0.1)-1", "=INT(1234567890123.999)", "=ROUND(2.5;40000)", "=ROUND(2.5;-40000)", "=ROUNDUP(2.5;1E10)", "=ROUNDDOWN(2.5;-1E300)",
                "=ROUND(0.1+0.2;15)", "=ROUND(0.1+0.2;16)", "=ROUND(4.35*100;15)", "=ROUND(1/3;15)", "=ROUND(2/3;16)", "=ROUNDDOWN(0.1+0.2;15)", "=ROUND(123456789012345.6;2)", "=ROUND(1234567890123456;2)", "=ROUNDUP(0.1+0.2;15)", "=ROUNDUP(1/3;15)", "=ROUNDDOWN(2/3;15)",
                "=DATE(0;1;1)", "=DATE(99;1;1)", "=DATE(30;1;1)", "=DATE(100;1;1)",
                "=\"é\"<\"f\"", "=\"é\">\"f\"", "=\"Z\"<\"a\"",
                "=DATE(1899;12;30)", "=DATE(1900;1;1)", "=DATE(9999;12;31)", "=DATE(10000;1;1)", "=DATE(2024.9;1.9;1.9)", "=DATE(-1;1;1)",
                "=DATE(2000;1;32767)", "=DATE(2000;1;32768)", "=DATE(2000;32767;1)", "=DATE(2000;32768;1)", "=DATE(2000;1;1.9999999999999998)", "=DATE(2000;0.9999999999999999;1)",
                "=1+2*3", "=2^3^2", "=-2^2", "=2^-1", "=(1+2)*3", "=10/4", "=1/0", "=0^0", "=0^-1", "=(-8)^(1/3)", "=2^1024", "=10%", "=50%%",
                "=200*5%", "=\"a\"&\"b\"", "=1&2", "=TRUE()&\"x\"", "=1.5&\"\"", "=\"a\"+1", "=\"3\"+1", "=TRUE()+1", "=-\"3\"", "=-TRUE()",
                "=1=1", "=1=TRUE()", "=\"a\"=\"A\"", "=\"a\"<\"b\"", "=\"a\"<1", "=1<\"a\"", "=TRUE()>5", "=[.A4]=0", "=[.A4]=\"\"", "=[.B4]=\"\"",
                "=[.A1]<>[.A2]", "=1E300*1E300", "=1E-300/1E300", "=0.1+0.2", "=1/3", "=2/3*3", "=100000*100000*100000", "=1E21", "=123456789012345678",
                "=0.1+0.2=0.3", "=0.1+0.2>0.3", "=0.1+0.2<=0.3", "=1/3*3=1", "=(0.1+0.2)-0.3=0",
                "=INT(4.35*100)", "=INT(0.29*100)", "=INT(8.2-0.2)", "=INT((0.1+0.7)*10)", "=INT(2.9999999999999996)", "=INT(-2.9999999999999996)",
                "=INT(0.99999999999999989)", "=INT(1E15+0.9999)", "=INT(3000000000000.7)", "=INT(-0.5)",
                "=0.3-0.1-0.2", "=0.1+0.2-0.3", "=1-0.9-0.1", "=0.7+0.1-0.8", "=0.1*3-0.3", "=SUM(0.1;0.2;-0.3)", "=ABS(0.1+0.2-0.3)",
                "=0.3-0.1-0.2=0",
                "=DATE(1582;10;14)", "=DATE(1582;10;15)", "=DATE(1581;12;31)", "=DATE(1500;1;1)", "=DATE(1000;1;1)",
                "=LEFT(\"abc\";1.9999999999999998)", "=RIGHT(\"abc\";2.9999999999999996)", "=LEFT(\"abc\";0.9999999999999999)", "=MID(\"abcd\";2;1.9999999999999998)", "=REPT(\"a\";2.9999999999999996)", "=SUBSTITUTE(\"bbb\";\"b\";\"x\";1.9999999999999998)", "=INDEX([.A1:.A3];1.9999999999999998)", "=INDEX([.A1:.A3];0.9999999999999999)", "=SMALL([.A1:.A3];1.9999999999999998)", "=SMALL([.A1:.A3];2.5)", "=LARGE([.A1:.A3];1.5)", "=LARGE([.A1:.A3];0.5)", "=LARGE([.A1:.A3];2.5)", "=FIND(\"b\";\"abcb\";2.9999999999999996)", 
                "=INDEX([.A1:.A1];0)", "=INDEX([.A1:.A1];0;0)", "=INDEX([.A1:.A1];1E-308)", "=INDEX([.A1:.A2];1;0)", "=INDEX([.A1:.B1];0;1)", 
                "=LEN(1.5E-8)", "=1E20&\"\"", "=1E21&\"\"", "=123456789012345678&\"\"",
                "=COUNT()", "=COUNTA()", "=LARGE(5;1)", "=SMALL(5;1)", "=INT(\"TRUE\")", "=ABS(\"TRUE\")",
                "=2^-1074", "=2^-1075", "=1E-320", "=1E-300*1E-300",
                "=COUNTIF([.B1:.B6];\">\")", "=COUNTIF([.B1:.B6];\">=\")", "=COUNTIF([.B1:.B6];\"<\")", "=SUMIF([.B1:.B6];\">\";[.A1:.A6])",
                "=COUNTIF([.A1:.A6];\"TRUE\")");

    /** Формули, де LibreOffice свідомо дає інший результат, з номерами відхилень у docs/deviations.md. */
    private static final Map<String, String> EXPECTED = Map.ofEntries(
            Map.entry("=ISERROR(NOSUCH(1))", "DEV-10"),
            Map.entry("=COUNT()", "DEV-76"),
            Map.entry("=COUNTA()", "DEV-76"),
            Map.entry("=LARGE(5;1)", "DEV-76"),
            Map.entry("=SMALL(5;1)", "DEV-76"),
            Map.entry("=INT(\"TRUE\")", "DEV-76"),
            Map.entry("=ABS(\"TRUE\")", "DEV-76"),
            Map.entry("=LEN(1.5E-8)", "DEV-77"),
            Map.entry("=1E20&\"\"", "DEV-77"),
            Map.entry("=1E21&\"\"", "DEV-77"),
            Map.entry("=123456789012345678&\"\"", "DEV-77"),
            Map.entry("=INDEX(5;1)", "DEV-75"),
            Map.entry("=INDEX(5;1;1)", "DEV-75"),
            Map.entry("=INDEX(\"a\";1)", "DEV-75"),
            Map.entry("=SUM(\"5\";2)", "DEV-40"),
            Map.entry("=MAX(\"3\";2)", "DEV-40"),
            Map.entry("=AND(\"TRUE\";1)", "DEV-41"),
            Map.entry("=LEN(TRUE())", "DEV-41"),
            Map.entry("=TRUE()&\"x\"", "DEV-41"),
            Map.entry("=LEN(0.1+0.2)", "DEV-42"),
            Map.entry("=LEN(1/3)", "DEV-42"),
            Map.entry("=DATE(10000;1;1)", "DEV-43"),
            Map.entry("=DATE(2000;1;32768)", "DEV-20"),
            Map.entry("=DATE(2000;32768;1)", "DEV-20"),
            Map.entry("=DATE(2000;1;1.9999999999999998)", "DEV-20"),
            Map.entry("=DATE(2000;0.9999999999999999;1)", "DEV-20"),
            Map.entry("=0^-1", "DEV-44"),
            Map.entry("=(-8)^(1/3)", "DEV-44"),
            Map.entry("=1=TRUE()", "DEV-45"),
            Map.entry("=0.1+0.2=0.3", "DEV-47"),
            Map.entry("=0.1+0.2>0.3", "DEV-47"),
            Map.entry("=0.1+0.2<=0.3", "DEV-47"),
            Map.entry("=(0.1+0.2)-0.3=0", "DEV-47"),
            Map.entry("=TRUE()>5", "DEV-45"),
            Map.entry("=\"a\"=\"A\"", "DEV-46"),
            Map.entry("=LOWER(TRUE())", "DEV-48"),
            Map.entry("=UPPER(TRUE())", "DEV-48"),
            Map.entry("=UPPER(\"ß\")", "DEV-60"),
            Map.entry("=LOWER(\"İ\")", "DEV-60"),
            Map.entry("=-TRUE()", "DEV-45"),
            Map.entry("=DATE(0;1;1)", "DEV-62"),
            Map.entry("=DATE(99;1;1)", "DEV-62"),
            Map.entry("=DATE(30;1;1)", "DEV-62"),
            Map.entry("=DATE(100;1;1)", "DEV-62"),
            Map.entry("=\"é\"<\"f\"", "DEV-64"),
            Map.entry("=\"é\">\"f\"", "DEV-64"),
            Map.entry("=VLOOKUP(2;[.A1:.C6];4)", "DEV-56"),
            Map.entry("=LARGE([.A1:.A6];100)", "DEV-54"),
            Map.entry("=LARGE([.A1:.A6];0)", "DEV-54"),
            Map.entry("=0.3-0.1-0.2", "DEV-66"),
            Map.entry("=0.1+0.2-0.3", "DEV-66"),
            Map.entry("=1-0.9-0.1", "DEV-66"),
            Map.entry("=0.7+0.1-0.8", "DEV-66"),
            Map.entry("=0.1*3-0.3", "DEV-66"),
            Map.entry("=SUM(0.1;0.2;-0.3)", "DEV-66"),
            Map.entry("=ABS(0.1+0.2-0.3)", "DEV-66"),
            Map.entry("=0.3-0.1-0.2=0", "DEV-66"),
            Map.entry("=DATE(1582;10;14)", "DEV-67"),
            Map.entry("=DATE(1581;12;31)", "DEV-67"),
            Map.entry("=DATE(1500;1;1)", "DEV-67"),
            Map.entry("=DATE(1000;1;1)", "DEV-67"),
            Map.entry("=2^-1074", "DEV-68"),
            Map.entry("=2^-1075", "DEV-68"),
            Map.entry("=1E-320", "DEV-68"),
            Map.entry("=COUNTIF([.B1:.B6];\">\")", "DEV-69"),
            Map.entry("=COUNTIF([.B1:.B6];\">=\")", "DEV-69"),
            Map.entry("=SUMIF([.B1:.B6];\">\";[.A1:.A6])", "DEV-69"),
            Map.entry("=COUNTIF([.A1:.A6];\"TRUE\")", "DEV-69"),
            Map.entry("=+\"abc\"", "DEV-71"),
            Map.entry("=+\"5\"", "DEV-71"),
            Map.entry("=0.5^1E15", "DEV-72"),
            Map.entry("=SUM(0.1;0.1;0.1;0.1;0.1;0.1;0.1;0.1;0.1;0.1)-1", "DEV-66"),
            Map.entry("=LEN(2^53)", "DEV-42"),
            Map.entry("=LEN(2^63)", "DEV-42"),
            Map.entry("=LEN(9007199254740993)", "DEV-42"),
            Map.entry("=RIGHT(2^53;3)", "DEV-42"),
            Map.entry("=REPT(\"a\";32768)", "DEV-59"),
            Map.entry("=LEN(REPT(\"ab\";16384))", "DEV-59"),
            Map.entry("=REPT(\"\";9223372036854775807)", "DEV-74"),
            Map.entry("=LARGE([.A1:.A6];9223372036854775807)", "DEV-74"),
            Map.entry("=SMALL([.A1:.A6];2147483648)", "DEV-74"),
            Map.entry("=INDEX([.A1:.A6];2147483648)", "DEV-74"),
            Map.entry("=INDEX([.A1:.A6];9223372036854775807)", "DEV-74"),
            Map.entry("=INDEX([.A1:.A6];1;2147483648)", "DEV-74"),
            Map.entry("=VLOOKUP(2;[.A1:.C6];2147483648)", "DEV-74"),
            Map.entry("=VLOOKUP(2;[.A1:.C6];9223372036854775807)", "DEV-74"),
            Map.entry("=VLOOKUP(1;[.A1:.XFD2];16385;0)", "DEV-56"),
            Map.entry("=SMALL([.A1:.A6];100)", "DEV-54"));
}
