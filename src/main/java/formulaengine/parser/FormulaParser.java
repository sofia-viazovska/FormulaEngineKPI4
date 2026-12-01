package formulaengine.parser;

/** Розбір тексту формули в дерево та зворотний канонічний друк. */
public interface FormulaParser {

    /** Без винятків на будь-якому вводі: або {@link ParseResult.Success}, або {@link ParseResult.Failure} з позицією. */
    ParseResult parse(String formula);

    /** Канонічний запис виразу без початкового {@code =}: {@code parse(print(ast))} дає той самий {@code ast}. */
    String print(Ast ast);

    /** Канонічний запис формули з початковим {@code =} або {@code ==}. */
    String print(Formula formula);
}
