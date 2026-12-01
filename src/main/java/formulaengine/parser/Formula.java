package formulaengine.parser;

import java.util.Objects;

/**
 * Формула як значення предметної області: дерево виразу й ознака «перераховувати щоразу». Принтер працює з нею, а не з
 * результатом розбору, тож код, що переписує дерево, не мусить вдавати, що розбір відбувся.
 *
 * @param forceRecalc формула почалася з {@code ==}: перераховувати щоразу (5.2)
 */
public record Formula(Ast ast, boolean forceRecalc) {

    public Formula {
        Objects.requireNonNull(ast, "ast");
    }
}
