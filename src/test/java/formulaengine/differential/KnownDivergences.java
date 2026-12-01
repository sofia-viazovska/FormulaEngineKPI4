package formulaengine.differential;

import formulaengine.differential.LibreOffice.Observed;
import formulaengine.value.ErrorValue;
import java.util.Optional;

/** Розбіжності з LibreOffice, які пояснено в docs/deviations.md: кожна має ідентифікатор відхилення. */
final class KnownDivergences {

    private KnownDivergences() {
    }

    static Optional<String> explain(DifferentialTest.Mismatch mismatch) {
        if (mismatch.ours() instanceof ErrorValue && mismatch.theirs() instanceof Observed.Error e && e.literal().startsWith("Err:")) {
            return Optional.of("DEV-36");
        }
        if (mismatch.ours() instanceof ErrorValue && mismatch.theirs() instanceof Observed.Error) {
            return Optional.of("DEV-39"); // обидві помилки, але різні: яка з кількох помилок перемагає, не визначено
        }
        return Optional.ofNullable(mismatch.scenario().expectedDivergences().get(mismatch.formula()));
    }
}
