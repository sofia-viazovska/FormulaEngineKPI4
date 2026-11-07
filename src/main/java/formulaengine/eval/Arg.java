package formulaengine.eval;

import formulaengine.ref.CellAddress;
import formulaengine.ref.RangeAddress;
import formulaengine.value.Value;
import java.util.List;
import java.util.Objects;
import java.util.function.BiConsumer;

/** Результат обчислення вузла: скалярне значення, посилання на діапазон або пропущений аргумент. */
public sealed interface Arg {

    record Scalar(Value value) implements Arg {
        public Scalar {
            Objects.requireNonNull(value, "value");
        }
    }

    /** Порожній аргумент між роздільниками: {@code IF(a;;b)}. */
    record Missing() implements Arg {
        public static final Missing INSTANCE = new Missing();
    }

    /** Посилання на клітинку або діапазон (клітинка — діапазон 1x1). Дані читаються лише за потреби. */
    record RangeArg(String sheet, RangeAddress address, CellAddress extent, CellReader reader) implements Arg {

        public int width() {
            return address.width();
        }

        public int height() {
            return address.height();
        }

        /** Частина діапазону, що перетинається з використаною областю аркуша; {@code null}, якщо перетину немає. */
        public RangeAddress clipped() {
            int right = Math.min(address.bottomRight().column(), extent.column());
            int bottom = Math.min(address.bottomRight().row(), extent.row());
            if (right < address.topLeft().column() || bottom < address.topLeft().row()) {
                return null;
            }
            return new RangeAddress(address.topLeft(), new CellAddress(right, bottom));
        }

        /** Викликає дію для кожної клітинки використаної частини діапазону, по рядках. Порожні клітини поза областю пропускаються. */
        public void forEachCell(BiConsumer<CellAddress, Value> action) {
            RangeAddress box = clipped();
            if (box == null) {
                return;
            }
            List<Value> values = reader.read(sheet, box);
            int width = box.width();
            for (int i = 0; i < values.size(); i++) {
                action.accept(new CellAddress(box.topLeft().column() + i % width, box.topLeft().row() + i / width), values.get(i));
            }
        }

        /** Значення клітинки за абсолютними координатами; викликач відповідає за те, щоб вони були в межах сітки. */
        public Value valueAt(int column, int row) {
            return reader.read(sheet, new CellAddress(column, row));
        }
    }
}
