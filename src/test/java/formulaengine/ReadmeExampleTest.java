package formulaengine;

import static org.assertj.core.api.Assertions.assertThat;

import formulaengine.journal.Edit;
import formulaengine.ref.CellAddress;
import formulaengine.value.NumberValue;
import formulaengine.version.VersionId;
import formulaengine.workbook.ChangeSet;
import formulaengine.workbook.SetCellResult;
import formulaengine.workbook.Sheet;
import formulaengine.workbook.Workbook;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Приклад із розділу «Приклад зі сторони UI» файлу README: той самий код, щоб перший приклад бібліотеки справді компілювався й працював. */
class ReadmeExampleTest {

    @Test
    void theExampleInTheReadmeCompilesAndDoesWhatItsCommentsSay() {
        List<ChangeSet> repainted = new ArrayList<>();
        Workbook wb = new Workbook();
        Sheet s = wb.addSheet("Sheet1");
        wb.subscribe(changes -> repainted.add(changes));

        s.setCell(CellAddress.of("A1"), "10");
        s.setCell(CellAddress.of("A2"), "20");
        SetCellResult r = s.setCell(CellAddress.of("A3"), "=SUM([.A1:.A2])");
        assertThat(r).isInstanceOf(SetCellResult.Accepted.class);
        assertThat(s.getValue(CellAddress.of("A3"))).isEqualTo(new NumberValue(30));

        SetCellResult bad = s.setCell(CellAddress.of("B1"), "=SUM([.A1:");
        assertThat(bad).isInstanceOfSatisfying(SetCellResult.Rejected.class, rejected -> assertThat(rejected.error().position()).isNotNegative());

        wb.undo();
        assertThat(s.getCell("A3").input()).isEmpty();
        wb.redo();
        assertThat(s.getValue(CellAddress.of("A3"))).isEqualTo(new NumberValue(30));

        VersionId v1 = wb.versions().save("before-edit");
        s.setCell(CellAddress.of("A1"), "100");
        List<Edit> d = wb.versions().diff(v1, wb.versions().current());
        assertThat(d).hasSize(1);
        wb.versions().restore(v1);
        assertThat(s.getValue(CellAddress.of("A1"))).isEqualTo(new NumberValue(10));
        assertThat(s.getValue(CellAddress.of("A3"))).isEqualTo(new NumberValue(30));
        assertThat(repainted).isNotEmpty();
    }
}
