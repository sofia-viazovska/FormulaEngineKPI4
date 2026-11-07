package formulaengine.value;

/** Значення клітинки або результат формули (розділ 4 специфікації: Number, Text, Logical, Empty Cell, Error). */
public sealed interface Value permits NumberValue, TextValue, LogicalValue, EmptyValue, ErrorValue {
}
