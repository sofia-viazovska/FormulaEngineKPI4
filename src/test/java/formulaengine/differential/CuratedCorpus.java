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
                "=AVERAGEIF([.A1:.A6];\">1\")", "=AVERAGEIF([.A1:.A6];\">1\";[.C1:.C6])", "=AVERAGEIF([.B1:.B6];\"apple\";[.A1:.A6])",
                "=AVERAGEIF([.A1:.A6];\">100\";[.C1:.C6])", "=AVERAGEIF([.B1:.B6];\"<>apple\";[.C1:.C6])",
                "=INDEX([.A1:.C6];2;3)", "=INDEX([.A1:.C6];1;1)", "=INDEX([.A1:.C6];6;3)", "=INDEX([.A1:.C6];7;1)", "=INDEX([.A1:.C6];2)",
                "=INDEX([.A1:.A6];3)", "=INDEX([.A1:.C1];2)", "=INDEX([.A1:.C6];0;1)", "=INDEX([.A1:.C6];1;0)", "=INDEX([.A1:.C6];2.9;1.9)",
                "=MATCH(2;[.A1:.A6])", "=MATCH(2;[.A1:.A6];0)", "=MATCH(2.5;[.A1:.A6])", "=MATCH(2.5;[.A1:.A6];0)", "=MATCH(100;[.A1:.A6])",
                "=MATCH(\"apple\";[.B1:.B6];0)", "=MATCH(\"APPLE\";[.B1:.B6];0)", "=MATCH(\"zzz\";[.B1:.B6];0)", "=MATCH(2;[.A1:.C6];0)",
                "=MATCH(2;[.A1:.A6];-1)", "=MATCH(-100;[.A1:.A6];-1)",
                "=RIGHT(\"hello\";2)", "=RIGHT(\"hello\")", "=RIGHT(\"hello\";0)", "=RIGHT(\"hello\";10)", "=RIGHT(\"hello\";-1)", "=RIGHT(12345;2)",
                "=RIGHT([.A4];2)", "=MID(\"hello\";2;3)", "=MID(\"hello\";1;5)", "=MID(\"hello\";4;100)", "=MID(\"hello\";6;2)", "=MID(\"hello\";0;1)",
                "=MID(\"hello\";2;-1)", "=MID(12345;2;2)", "=UPPER(\"abc\")", "=UPPER(\"héllo\")", "=UPPER(1.5)", "=LOWER(\"ABC\")", "=LOWER(\"ÀÉ\")",
                "=UPPER([.A4])", "=LOWER(TRUE())", "=UPPER(TRUE())",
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
                "=DATE(1899;12;30)", "=DATE(1900;1;1)", "=DATE(9999;12;31)", "=DATE(10000;1;1)", "=DATE(2024.9;1.9;1.9)", "=DATE(-1;1;1)",
                "=1+2*3", "=2^3^2", "=-2^2", "=2^-1", "=(1+2)*3", "=10/4", "=1/0", "=0^0", "=0^-1", "=(-8)^(1/3)", "=2^1024", "=10%", "=50%%",
                "=200*5%", "=\"a\"&\"b\"", "=1&2", "=TRUE()&\"x\"", "=1.5&\"\"", "=\"a\"+1", "=\"3\"+1", "=TRUE()+1", "=-\"3\"", "=-TRUE()",
                "=1=1", "=1=TRUE()", "=\"a\"=\"A\"", "=\"a\"<\"b\"", "=\"a\"<1", "=1<\"a\"", "=TRUE()>5", "=[.A4]=0", "=[.A4]=\"\"", "=[.B4]=\"\"",
                "=[.A1]<>[.A2]", "=1E300*1E300", "=1E-300/1E300", "=0.1+0.2", "=1/3", "=2/3*3", "=100000*100000*100000", "=1E21", "=123456789012345678",
                "=0.1+0.2=0.3", "=0.1+0.2>0.3", "=0.1+0.2<=0.3", "=1/3*3=1", "=(0.1+0.2)-0.3=0");

    /** Формули, де LibreOffice свідомо дає інший результат, з номерами відхилень у docs/deviations.md. */
    private static final Map<String, String> EXPECTED = Map.ofEntries(
            Map.entry("=ISERROR(NOSUCH(1))", "DEV-10"),
            Map.entry("=SUM(\"5\";2)", "DEV-40"),
            Map.entry("=MAX(\"3\";2)", "DEV-40"),
            Map.entry("=AND(\"TRUE\";1)", "DEV-41"),
            Map.entry("=LEN(TRUE())", "DEV-41"),
            Map.entry("=TRUE()&\"x\"", "DEV-41"),
            Map.entry("=LEN(0.1+0.2)", "DEV-42"),
            Map.entry("=LEN(1/3)", "DEV-42"),
            Map.entry("=DATE(10000;1;1)", "DEV-43"),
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
            Map.entry("=UPPER(TRUE())", "DEV-48"));
}
