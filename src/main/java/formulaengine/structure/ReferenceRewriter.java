package formulaengine.structure;

import formulaengine.parser.Ast;
import java.util.function.Function;

/** Перебудовує дерево формули, замінюючи кожне посилання результатом функції; решта вузлів не змінюється. */
final class ReferenceRewriter {

    private ReferenceRewriter() {
    }

    static Ast map(Ast node, Function<Ast.Reference, Ast> rewrite) {
        return switch (node) {
            case Ast.Reference reference -> rewrite.apply(reference);
            case Ast.Unary u -> new Ast.Unary(u.op(), map(u.operand(), rewrite));
            case Ast.Percent p -> new Ast.Percent(map(p.operand(), rewrite));
            case Ast.Binary b -> new Ast.Binary(b.op(), map(b.left(), rewrite), map(b.right(), rewrite));
            case Ast.Call call -> new Ast.Call(call.name(), call.args().stream().map(arg -> map(arg, rewrite)).toList());
            case Ast.NumberLit n -> n;
            case Ast.TextLit t -> t;
            case Ast.BrokenRef b -> b;
            case Ast.EmptyArg e -> e;
        };
    }
}
