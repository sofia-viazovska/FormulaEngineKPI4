package formulaengine.ref;

import static org.assertj.core.api.Assertions.assertThat;

import net.jqwik.api.Arbitraries;
import net.jqwik.api.Arbitrary;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.Provide;

/** P-01 (частина): print → parse повертає ту саму адресу для будь-якої коректної клітинки. */
class CellAddressProperties {

    @Provide
    Arbitrary<CellAddress> addresses() {
        return Arbitraries.integers().between(1, CellAddress.MAX_COLUMN)
                .flatMap(c -> Arbitraries.integers().between(1, CellAddress.MAX_ROW)
                        .map(r -> new CellAddress(c, r)));
    }

    @Property
    void printThenParseRoundTrips(@ForAll("addresses") CellAddress address) {
        assertThat(CellAddress.of(address.toString())).isEqualTo(address);
    }

    @Property
    void parsingIsCaseInsensitive(@ForAll("addresses") CellAddress address) {
        assertThat(CellAddress.of(address.toString().toLowerCase())).isEqualTo(address);
    }
}
