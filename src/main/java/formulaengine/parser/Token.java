package formulaengine.parser;

/** Лексема: тип, позиція початку й корисне навантаження (число, рядок, посилання або ім'я функції). */
record Token(Kind kind, int position, Object value) {

    enum Kind {
        NUMBER, TEXT, REFERENCE, NAME,
        PLUS, MINUS, STAR, SLASH, CARET, AMP, PERCENT,
        EQ, NE, LT, LE, GT, GE,
        LPAREN, RPAREN, SEMICOLON,
        END
    }
}
