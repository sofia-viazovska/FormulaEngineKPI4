package formulaengine.ui;

import static org.assertj.core.api.Assertions.assertThat;

import formulaengine.ref.CellAddress;
import formulaengine.value.ErrorCode;
import formulaengine.value.ErrorValue;
import formulaengine.value.NumberValue;
import formulaengine.value.TextValue;
import formulaengine.workbook.CellView;
import formulaengine.workbook.Sheet;
import formulaengine.workbook.Workbook;
import java.util.ArrayList;
import java.util.List;
import java.util.TreeSet;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Демонстраційна книга: достатньо велика, правильно рахується, помилки в ній лише навмисні. */
class ShowcaseTest {

    private Workbook book;

    @BeforeEach
    void setUp() {
        book = Showcase.book();
    }

    private double number(String sheet, String cell) {
        return ((NumberValue) book.sheet(sheet).getValue(CellAddress.of(cell))).value();
    }

    @Test
    void theBookHasFourSheetsAndHundredsOfCellsWithMostOfThemFormulas() {
        assertThat(book.sheetNames()).containsExactlyInAnyOrder("Продажі", "Прайс", "Підсумок", "Лабораторія");
        int cells = 0;
        int formulas = 0;
        for (String name : book.sheetNames()) {
            for (CellView view : book.sheet(name).cells().values()) {
                cells++;
                formulas += view.formula() ? 1 : 0;
            }
        }
        assertThat(cells).isGreaterThan(450);
        assertThat(formulas).isGreaterThan(300);
    }

    @Test
    void theOnlyErrorsAreTheDeliberateOnesInTheLaboratory() {
        List<String> errors = new ArrayList<>();
        for (String name : book.sheetNames()) {
            book.sheet(name).cells().forEach((address, view) -> {
                if (view.value() instanceof ErrorValue) {
                    errors.add(name + "!" + address);
                }
            });
        }
        assertThat(new TreeSet<>(errors)).containsExactly(
                "Лабораторія!B29", "Лабораторія!B30", "Лабораторія!B31", "Лабораторія!B32", "Лабораторія!B33",
                "Лабораторія!B34", "Лабораторія!B35");
        Sheet lab = book.sheet("Лабораторія");
        assertThat(lab.getValue("B29")).isEqualTo(ErrorValue.DIV0);
        assertThat(lab.getValue("B30")).isEqualTo(ErrorValue.NA);
        assertThat(lab.getValue("B31")).isEqualTo(ErrorValue.NUM);
        assertThat(lab.getValue("B32")).isEqualTo(ErrorValue.NAME);
        assertThat(lab.getValue("B33")).isEqualTo(ErrorValue.DIV0);
        assertThat(lab.getValue("B34")).isEqualTo(new ErrorValue(ErrorCode.CIRCULAR));
        assertThat(lab.getValue("B35")).isEqualTo(new ErrorValue(ErrorCode.CIRCULAR));
    }

    @Test
    void theSummaryAgreesWithTheSalesItSummarises() {
        double total = number("Підсумок", "B3");
        assertThat(number("Підсумок", "B4")).isEqualTo(Showcase.ORDERS);
        assertThat(number("Підсумок", "B17") + number("Підсумок", "B18") + number("Підсумок", "B19")).isCloseTo(total, org.assertj.core.data.Offset.offset(0.005));
        double byMonth = 0;
        for (int row = 22; row <= 27; row++) {
            byMonth += number("Підсумок", "B" + row);
        }
        assertThat(byMonth).isCloseTo(total, org.assertj.core.data.Offset.offset(0.005));
        assertThat(number("Підсумок", "B7")).isGreaterThanOrEqualTo(number("Підсумок", "B8"));
        assertThat(number("Підсумок", "B8")).isGreaterThanOrEqualTo(number("Підсумок", "B9"));
        assertThat(number("Підсумок", "B12")).isGreaterThan(total);
        assertThat(number("Підсумок", "B13")).isCloseTo(number("Підсумок", "B12") - total, org.assertj.core.data.Offset.offset(0.005));
        assertThat(book.sheet("Підсумок").getValue("B31")).isInstanceOf(TextValue.class);
    }

    @Test
    void everySaleTakesItsPriceFromThePriceListAndAppliesTheDiscountRule() {
        Sheet sales = book.sheet("Продажі");
        for (int row = 2; row <= Showcase.ORDERS + 1; row++) {
            double quantity = ((NumberValue) sales.getValue("D" + row)).value();
            double discount = ((NumberValue) sales.getValue("F" + row)).value();
            assertThat(discount).isEqualTo(quantity >= 10 ? 10 : quantity >= 5 ? 5 : 0);
            double expected = Math.round(quantity * ((NumberValue) sales.getValue("E" + row)).value() * (1 - discount / 100) * 100) / 100.0;
            assertThat(((NumberValue) sales.getValue("G" + row)).value()).isEqualTo(expected);
        }
    }

    @Test
    void changingAPriceReachesTheSummaryThroughTwoSheets() {
        double before = number("Підсумок", "B3");
        book.sheet("Прайс").setCell("C2", "1");
        assertThat(number("Підсумок", "B3")).isLessThan(before);
    }

    @Test
    void theFibonacciChainRecalculatesWhenItsFirstCellChanges() {
        Sheet lab = book.sheet("Лабораторія");
        assertThat(lab.getValue("O27")).isEqualTo(new NumberValue(75025));
        lab.setCell("O3", "2");
        assertThat(lab.getValue("O27")).isNotEqualTo(new NumberValue(75025));
        assertThat(book.undo()).isTrue();
        assertThat(lab.getValue("O27")).isEqualTo(new NumberValue(75025));
    }

    @Test
    void theMultiplicationTableUsesMixedReferences() {
        Sheet lab = book.sheet("Лабораторія");
        assertThat(lab.getValue("E3")).isEqualTo(new NumberValue(1));
        assertThat(lab.getValue("M11")).isEqualTo(new NumberValue(81));
        assertThat(lab.getValue("H6")).isEqualTo(new NumberValue(16));
    }

    @Test
    void theStartIsOneJournalEntryAndOneVersion() {
        assertThat(book.history()).containsExactly("Початкові дані");
        assertThat(book.versions().list()).hasSize(1);
        assertThat(book.versions().list().get(0).name()).isEqualTo("Стартовий стан");
    }
}
