package formulaengine.eval;

import static formulaengine.eval.EvalTestSupport.show;
import static org.assertj.core.api.Assertions.assertThat;

import formulaengine.eval.functions.FunctionRegistry;
import formulaengine.workbook.Sheet;
import formulaengine.workbook.Workbook;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * Матриця «функція × вид клітинки» (клас 1 відгуків): кожна функція реєстру береться над кожним із восьми видів
 * клітинки в позиції одного аргумента — число, текст, порожня клітинка, порожній текст, TRUE, FALSE, помилка,
 * від'ємне дробове. Клітинка стоїть у справжній книзі, тож перевіряється і читання клітинки, і саме обчислення.
 * <p>
 * Очікування — не знімок поведінки навмання: кожен рядок є також у диференційному корпусі D-04
 * ({@code CuratedCorpus.kindsScenario}), де його звірено з LibreOffice 26.8.3.1; розбіжності з ним названо
 * відхиленнями у docs/deviations.md (DEV-37, DEV-40, DEV-41, DEV-45, DEV-57 та інші). Нова функція без рядка тут
 * валить {@link #everyRegisteredFunctionHasARow}.
 * <pre>
 *   A1 = 5   A2 = "text"   A3 = (порожньо)   A4 = ""   A5 = TRUE   A6 = FALSE   A7 = 1/0   A8 = -2.5
 *   C1..C8 = 1..8
 * </pre>
 */
class CellKindMatrixTest {

    private static Sheet sheet;

    @BeforeAll
    static void book() {
        sheet = new Workbook().addSheet("S");
        String[] kinds = {"5", "text", null, "=\"\"", "=TRUE()", "=FALSE()", "=1/0", "-2.5"};
        for (int row = 0; row < kinds.length; row++) {
            if (kinds[row] != null) {
                sheet.setCell("A" + (row + 1), kinds[row]);
            }
            sheet.setCell("C" + (row + 1), String.valueOf(row + 1));
        }
    }

    private static String at(String pattern, int row) {
        sheet.setCell("E1", "=" + pattern.replace("ROW_", String.valueOf(row)).replace("%s", "[.A" + row + "]"));
        return show(sheet.getValue("E1"));
    }

    @ParameterizedTest(name = "{0}")
    @CsvSource(delimiter = '|', textBlock = """
            SUM(%s)                           | 5 | 0 | 0 | 0 | 0 | 0 | #DIV/0! | -2.5
            SUM(%s;1)                         | 6 | 1 | 1 | 1 | 1 | 1 | #DIV/0! | -1.5
            AVERAGE(%s;1)                     | 3 | 1 | 1 | 1 | 1 | 1 | #DIV/0! | -0.75
            MIN(%s;5)                         | 5 | 5 | 5 | 5 | 5 | 5 | #DIV/0! | -2.5
            MAX(%s;-5)                        | 5 | -5 | -5 | -5 | -5 | -5 | #DIV/0! | -2.5
            COUNT(%s)                         | 1 | 0 | 0 | 0 | 0 | 0 | 0 | 1
            COUNTA(%s)                        | 1 | 1 | 0 | 1 | 1 | 1 | 1 | 1
            PRODUCT(%s;2)                     | 10 | 2 | 2 | 2 | 2 | 2 | #DIV/0! | -5
            MEDIAN(%s;5)                      | 5 | 5 | 5 | 5 | 5 | 5 | #DIV/0! | 1.25
            ABS(%s)                           | 5 | #VALUE! | 0 | #VALUE! | 1 | 0 | #DIV/0! | 2.5
            INT(%s)                           | 5 | #VALUE! | 0 | #VALUE! | 1 | 0 | #DIV/0! | -3
            SQRT(%s)                          | 2.23606797749979 | #VALUE! | 0 | #VALUE! | 1 | 0 | #DIV/0! | #NUM!
            ROUND(%s;0)                       | 5 | #VALUE! | 0 | #VALUE! | 1 | 0 | #DIV/0! | -3
            ROUNDUP(%s;0)                     | 5 | #VALUE! | 0 | #VALUE! | 1 | 0 | #DIV/0! | -3
            ROUNDDOWN(%s;0)                   | 5 | #VALUE! | 0 | #VALUE! | 1 | 0 | #DIV/0! | -2
            MOD(%s;3)                         | 2 | #VALUE! | 0 | #VALUE! | 1 | 0 | #DIV/0! | 0.5
            LEN(%s)                           | 1 | 4 | 0 | 0 | 4 | 5 | #DIV/0! | 4
            LEFT(%s;1)                        | "5" | "t" | "" | "" | "T" | "F" | #DIV/0! | "-"
            RIGHT(%s;1)                       | "5" | "t" | "" | "" | "E" | "E" | #DIV/0! | "5"
            MID(%s;1;2)                       | "5" | "te" | "" | "" | "TR" | "FA" | #DIV/0! | "-2"
            UPPER(%s)                         | "5" | "TEXT" | "" | "" | "TRUE" | "FALSE" | #DIV/0! | "-2.5"
            LOWER(%s)                         | "5" | "text" | "" | "" | "true" | "false" | #DIV/0! | "-2.5"
            TRIM(%s)                          | "5" | "text" | "" | "" | "TRUE" | "FALSE" | #DIV/0! | "-2.5"
            REPT(%s;2)                        | "55" | "texttext" | "" | "" | "TRUETRUE" | "FALSEFALSE" | #DIV/0! | "-2.5-2.5"
            FIND("x";%s)                      | #VALUE! | 3 | #VALUE! | #VALUE! | #VALUE! | #VALUE! | #DIV/0! | #VALUE!
            SUBSTITUTE(%s;"e";"y")            | "5" | "tyxt" | "" | "" | "TRUE" | "FALSE" | #DIV/0! | "-2.5"
            EXACT(%s;"text")                  | FALSE | TRUE | FALSE | FALSE | FALSE | FALSE | #DIV/0! | FALSE
            %s&"!"                            | "5!" | "text!" | "!" | "!" | "TRUE!" | "FALSE!" | #DIV/0! | "-2.5!"
            %s+1                              | 6 | #VALUE! | 1 | #VALUE! | 2 | 1 | #DIV/0! | -1.5
            -%s                               | -5 | #VALUE! | 0 | #VALUE! | -1 | 0 | #DIV/0! | 2.5
            %s=0                              | FALSE | FALSE | TRUE | FALSE | FALSE | FALSE | #DIV/0! | FALSE
            %s=""                             | FALSE | FALSE | TRUE | TRUE | FALSE | FALSE | #DIV/0! | FALSE
            %s=TRUE()                         | FALSE | FALSE | FALSE | FALSE | TRUE | FALSE | #DIV/0! | FALSE
            %s<1                              | FALSE | FALSE | TRUE | FALSE | FALSE | FALSE | #DIV/0! | TRUE
            IF(%s;1;2)                        | 1 | #VALUE! | 2 | #VALUE! | 1 | 2 | #DIV/0! | 1
            AND(%s)                           | TRUE | #VALUE! | #VALUE! | #VALUE! | TRUE | FALSE | #DIV/0! | TRUE
            OR(%s)                            | TRUE | #VALUE! | #VALUE! | #VALUE! | TRUE | FALSE | #DIV/0! | TRUE
            ISBLANK(%s)                       | FALSE | FALSE | TRUE | FALSE | FALSE | FALSE | FALSE | FALSE
            ISERROR(%s)                       | FALSE | FALSE | FALSE | FALSE | FALSE | FALSE | TRUE | FALSE
            VLOOKUP(%s;[.A1:.C8];3;FALSE())   | 1 | 2 | 4 | 4 | 5 | 6 | #DIV/0! | 8
            MATCH(%s;[.A1:.A8];0)             | 1 | 2 | 4 | 4 | 5 | 6 | #DIV/0! | 8
            COUNTIF([.A1:.A8];%s)             | 1 | 1 | 1 | 2 | 1 | 1 | #DIV/0! | 1
            SUMIF([.A1:.A8];%s;[.C1:.C8])     | 1 | 2 | 6 | 7 | 5 | 6 | #DIV/0! | 8
            AVERAGEIF([.A1:.A8];%s;[.C1:.C8]) | 1 | 2 | 6 | 3.5 | 5 | 6 | #DIV/0! | 8
            RANK(%s;[.C1:.C8])                | 4 | #VALUE! | #N/A | #VALUE! | 8 | #N/A | #DIV/0! | #N/A
            INDEX([.C1:.C8];%s)               | 5 | #VALUE! | #VALUE! | #VALUE! | 1 | #VALUE! | #DIV/0! | #VALUE!
            SUM(INDEX([.A1:.A8];ROW_))        | 5 | 0 | 0 | 0 | 0 | 0 | #DIV/0! | -2.5
            DATE(%s;1;1)                      | -692132 | #VALUE! | #NUM! | #VALUE! | -693593 | #NUM! | #DIV/0! | #NUM!
            DATE(2000;%s;1)                   | 36647 | #VALUE! | 36495 | #VALUE! | 36526 | 36495 | #DIV/0! | 36434
            DATE(2000;1;%s)                   | 36530 | #VALUE! | 36525 | #VALUE! | 36526 | 36525 | #DIV/0! | 36523
            SUMPRODUCT(%s)                    | 5 | 0 | 0 | 0 | 0 | 0 | #DIV/0! | -2.5
            SUMPRODUCT(%s;[.C1])              | 5 | 0 | 0 | 0 | 0 | 0 | #DIV/0! | -2.5
            FALSE()&%s                        | "FALSE5" | "FALSEtext" | "FALSE" | "FALSE" | "FALSETRUE" | "FALSEFALSE" | #DIV/0! | "FALSE-2.5"
            SUMIF(%s;1)                       | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0
            AVERAGEIF(%s;1)                   | #DIV/0! | #DIV/0! | #DIV/0! | #DIV/0! | #DIV/0! | #DIV/0! | #DIV/0! | #DIV/0!
            COUNTIF(%s;1)                     | 0 | 0 | 0 | 0 | 1 | 0 | 0 | 0
            MIN(%s)                           | 5 | 0 | 0 | 0 | 0 | 0 | #DIV/0! | -2.5
            MAX(%s)                           | 5 | 0 | 0 | 0 | 0 | 0 | #DIV/0! | -2.5
            LARGE([.C1:.C8];%s)               | 4 | #VALUE! | #NUM! | #VALUE! | 8 | #NUM! | #DIV/0! | #NUM!
            SMALL([.C1:.C8];%s)               | 5 | #VALUE! | #NUM! | #VALUE! | 1 | #NUM! | #DIV/0! | #NUM!
            """)
    void everyKindOfCellInTheArgumentPosition(String pattern, String number, String text, String empty, String emptyText,
            String logicalTrue, String logicalFalse, String error, String negativeFraction) {
        assertThat(at(pattern, 1)).as("число").isEqualTo(number);
        assertThat(at(pattern, 2)).as("текст").isEqualTo(text);
        assertThat(at(pattern, 3)).as("порожня клітинка").isEqualTo(empty);
        assertThat(at(pattern, 4)).as("порожній текст").isEqualTo(emptyText);
        assertThat(at(pattern, 5)).as("TRUE").isEqualTo(logicalTrue);
        assertThat(at(pattern, 6)).as("FALSE").isEqualTo(logicalFalse);
        assertThat(at(pattern, 7)).as("помилка").isEqualTo(error);
        assertThat(at(pattern, 8)).as("від'ємне дробове").isEqualTo(negativeFraction);
    }

    /** Імена функцій у рядках таблиці вище: кожна функція реєстру має зустрітися хоча б раз. */
    @Test
    void everyRegisteredFunctionHasARow() throws java.io.IOException {
        String source = java.nio.file.Files.readString(java.nio.file.Path.of("src/test/java/formulaengine/eval/CellKindMatrixTest.java"));
        String table = source.substring(source.indexOf("textBlock = \"\"\""), source.indexOf("void everyKindOfCellInTheArgumentPosition"));
        Set<String> covered = new TreeSet<>();
        Matcher m = Pattern.compile("([A-Z][A-Z0-9]*)\\(").matcher(table);
        while (m.find()) {
            covered.add(m.group(1));
        }
        Set<String> missing = new TreeSet<>(FunctionRegistry.names());
        missing.removeAll(covered);
        assertThat(missing).as("функції без рядка в матриці «функція × вид клітинки»").isEmpty();
    }
}
