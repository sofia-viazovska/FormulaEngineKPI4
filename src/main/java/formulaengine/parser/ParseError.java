package formulaengine.parser;

/** Помилка розбору: зміщення в рядку (з 0) і повідомлення. Це звичайний результат, а не виняток. */
public record ParseError(int position, String message) {
}
