package formulaengine.eval;

/**
 * Діапазон, який формула хоче прочитати, більший за {@link CellReader#MAX_RANGE_CELLS}: читач відмовляється будувати
 * список значень такого розміру. Обчислювач перетворює виняток на {@code #VALUE!} у виклику функції (DEV-14).
 */
public final class RangeTooLargeException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    public RangeTooLargeException(long cells) {
        super("range of " + cells + " cells is larger than " + CellReader.MAX_RANGE_CELLS);
    }
}
