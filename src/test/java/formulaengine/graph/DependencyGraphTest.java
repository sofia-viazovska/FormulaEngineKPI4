package formulaengine.graph;

import formulaengine.ref.CellRef;
import static formulaengine.graph.GraphTestSupport.cyclic;
import static formulaengine.graph.GraphTestSupport.dep;
import static formulaengine.graph.GraphTestSupport.formula;
import static formulaengine.graph.GraphTestSupport.key;
import static formulaengine.graph.GraphTestSupport.order;
import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** U/G-тести графа: реєстрація залежностей, пошук залежних, порядок перерахунку і цикли. */
class DependencyGraphTest {

    @Test
    void registersAndReplacesDependencies() {
        DependencyGraph graph = new DependencyGraph();
        formula(graph, "B1", "A1");
        assertThat(graph.isFormula(key("B1"))).isTrue();
        assertThat(graph.isFormula(key("A1"))).isFalse();
        assertThat(graph.directDependents(key("A1"))).containsExactly(key("B1"));
        assertThat(graph.precedentsOf(key("B1"))).contains(List.of(dep("A1")));

        formula(graph, "B1", "A2", "C1:C3");
        assertThat(graph.directDependents(key("A1"))).isEmpty();
        assertThat(graph.directDependents(key("A2"))).containsExactly(key("B1"));
        assertThat(graph.directDependents(key("C2"))).containsExactly(key("B1"));
        assertThat(graph.formulaCount()).isEqualTo(1);
    }

    @Test
    void rangesOnTheEdgesOfTheGridAreTracked() {
        DependencyGraph graph = new DependencyGraph();
        graph.setFormula(key("T1"), List.of(dep("A1:A1048576")), false);
        graph.setFormula(key("T2"), List.of(dep("A1048576:B1048576")), false);
        graph.setFormula(key("T3"), List.of(dep("XFD1:XFD1")), false);
        graph.setFormula(key("T4"), List.of(dep("XFD1048576:XFD1048576")), false);
        graph.setFormula(key("T5"), List.of(dep("A1048575:A1048576")), false);
        assertThat(graph.directDependents(key("A1048576"))).containsExactlyInAnyOrder(key("T1"), key("T2"), key("T5"));
        assertThat(graph.directDependents(key("B1048576"))).containsExactly(key("T2"));
        assertThat(graph.directDependents(key("A1048575"))).containsExactlyInAnyOrder(key("T1"), key("T5"));
        assertThat(graph.directDependents(key("A1048574"))).containsExactly(key("T1"));
        assertThat(graph.directDependents(key("A1"))).containsExactly(key("T1"));
        assertThat(graph.directDependents(key("XFD1"))).containsExactly(key("T3"));
        assertThat(graph.directDependents(key("XFD1048576"))).containsExactly(key("T4"));
        assertThat(graph.directDependents(key("XFD2"))).isEmpty();
        graph.removeFormula(key("T2"));
        assertThat(graph.directDependents(key("B1048576"))).isEmpty();
        assertThat(graph.directDependents(key("A1048576"))).containsExactlyInAnyOrder(key("T1"), key("T5"));
    }

    @Test
    void removingAFormulaForgetsItsDependenciesAndFlag() {
        DependencyGraph graph = new DependencyGraph();
        graph.setFormula(key("B1"), List.of(dep("A1"), dep("C1:C3")), true);
        graph.removeFormula(key("B1"));
        assertThat(graph.isFormula(key("B1"))).isFalse();
        assertThat(graph.isForced(key("B1"))).isFalse();
        assertThat(graph.directDependents(key("A1"))).isEmpty();
        assertThat(graph.directDependents(key("C2"))).isEmpty();
        assertThat(graph.precedentsOf(key("B1"))).isEmpty();
        graph.removeFormula(key("B1")); // повторне видалення нічого не ламає
        assertThat(graph.formulaCount()).isZero();
    }

    @Test
    void dependentsAreFoundThroughRangesOnTheRightSheetOnly() {
        DependencyGraph graph = new DependencyGraph();
        graph.setFormula(key("S", "D1"), List.of(dep("Data", "A1:A3")), false);
        graph.setFormula(key("S", "D2"), List.of(dep("S", "A1:A3")), false);
        assertThat(graph.directDependents(key("Data", "A2"))).containsExactly(key("S", "D1"));
        assertThat(graph.directDependents(key("S", "A2"))).containsExactly(key("S", "D2"));
        assertThat(graph.directDependents(key("S", "A4"))).isEmpty();
        assertThat(graph.directDependents(key("S", "B2"))).isEmpty();
        assertThat(graph.directDependents(key("Data", "A3"))).containsExactly(key("S", "D1"));
        assertThat(graph.directDependents(key("Data", "A1"))).containsExactly(key("S", "D1"));
    }

    @Test
    void whenTwoFormulasShareARangeBothAreDependentsAndRemovalKeepsTheOther() {
        DependencyGraph graph = new DependencyGraph();
        formula(graph, "C1", "A1:A5");
        formula(graph, "C2", "A1:A5");
        assertThat(graph.directDependents(key("A3"))).containsExactlyInAnyOrder(key("C1"), key("C2"));
        graph.removeFormula(key("C1"));
        assertThat(graph.directDependents(key("A3"))).containsExactly(key("C2"));
    }

    @Test
    void formulasReferencingASheetAreFoundEvenIfTheSheetDoesNotExist() {
        DependencyGraph graph = new DependencyGraph();
        graph.setFormula(key("S", "A1"), List.of(dep("Later", "B2")), false);
        graph.setFormula(key("S", "A2"), List.of(dep("S", "B2"), dep("Later", "C1:C3")), false);
        graph.setFormula(key("S", "A3"), List.of(dep("S", "B2")), false);
        assertThat(graph.formulasReferencingSheet("Later")).containsExactlyInAnyOrder(key("S", "A1"), key("S", "A2"));
        assertThat(graph.formulasReferencingSheet("Nope")).isEmpty();
    }

    // ---- порядок перерахунку

    @Test
    void changingAValueCellPlansItsTransitiveDependentsInOrder() {
        DependencyGraph graph = new DependencyGraph();
        formula(graph, "B1", "A1");
        formula(graph, "C1", "B1");
        formula(graph, "D1", "C1");
        formula(graph, "Z9", "Y9"); // не зачеплена
        RecalcPlan plan = graph.plan(List.of(key("A1")));
        assertThat(order(plan)).containsExactly(key("B1"), key("C1"), key("D1"));
        assertThat(cyclic(plan)).isEmpty();
    }

    @Test
    void aChangedFormulaIsRecalculatedItselfBeforeItsDependents() {
        DependencyGraph graph = new DependencyGraph();
        formula(graph, "B1", "A1");
        formula(graph, "C1", "B1");
        assertThat(order(graph.plan(List.of(key("B1"))))).containsExactly(key("B1"), key("C1"));
    }

    @Test
    void aDiamondIsEvaluatedOnceWithTheJoinLast() {
        DependencyGraph graph = new DependencyGraph();
        formula(graph, "B1", "A1");
        formula(graph, "B2", "A1");
        formula(graph, "C1", "B1", "B2");
        RecalcPlan plan = graph.plan(List.of(key("A1")));
        assertThat(order(plan)).hasSize(3).containsOnlyOnce(key("B1"), key("B2"), key("C1"));
        assertThat(order(plan).indexOf(key("C1"))).isEqualTo(2);
    }

    @Test
    void anOrderRespectsRangeDependencies() {
        DependencyGraph graph = new DependencyGraph();
        formula(graph, "A3", "A1:A2");
        formula(graph, "A2", "A1");
        formula(graph, "B1", "A1:A3");
        assertThat(order(graph.plan(List.of(key("A1"))))).containsExactly(key("A2"), key("A3"), key("B1"));
    }

    @Test
    void anUnrelatedChangePlansNothing() {
        DependencyGraph graph = new DependencyGraph();
        formula(graph, "B1", "A1");
        assertThat(graph.plan(List.of(key("Q7"))).steps()).isEmpty();
        assertThat(graph.plan(List.of()).steps()).isEmpty();
    }

    @Test
    void forcedFormulasAreAlwaysPlannedTogetherWithTheirDependents() {
        DependencyGraph graph = new DependencyGraph();
        graph.setFormula(key("F1"), List.of(), true);
        formula(graph, "G1", "F1");
        formula(graph, "H1", "Y1");
        assertThat(graph.isForced(key("F1"))).isTrue();
        assertThat(order(graph.plan(List.of(key("Q7"))))).containsExactly(key("F1"), key("G1"));
    }

    // ---- цикли

    @Test
    void aSelfReferenceIsACycle() {
        DependencyGraph graph = new DependencyGraph();
        formula(graph, "A1", "A1");
        assertThat(cyclic(graph.plan(List.of(key("A1"))))).containsExactly(key("A1"));
    }

    @Test
    void aRangeThatContainsItsOwnCellIsACycle() {
        DependencyGraph graph = new DependencyGraph();
        formula(graph, "A3", "A1:A3");
        assertThat(cyclic(graph.plan(List.of(key("A3"))))).containsExactly(key("A3"));
        DependencyGraph column = new DependencyGraph();
        column.setFormula(key("A5"), List.of(dep("A1:A1048576")), false);
        assertThat(cyclic(column.plan(List.of(key("A5"))))).containsExactly(key("A5"));
    }

    @Test
    void everyMemberOfATwoAndThreeCellCycleIsMarked() {
        DependencyGraph graph = new DependencyGraph();
        formula(graph, "A1", "B1");
        formula(graph, "B1", "A1");
        assertThat(cyclic(graph.plan(List.of(key("A1"))))).containsExactlyInAnyOrder(key("A1"), key("B1"));

        DependencyGraph three = new DependencyGraph();
        formula(three, "A1", "A3");
        formula(three, "A2", "A1");
        formula(three, "A3", "A2");
        assertThat(cyclic(three.plan(List.of(key("A2"))))).containsExactlyInAnyOrder(key("A1"), key("A2"), key("A3"));
    }

    @Test
    void cellsFeedingAndFedByACycleAreNotCyclicAndComeInTheRightPlaces() {
        DependencyGraph graph = new DependencyGraph();
        formula(graph, "A1", "B1", "Z1");   // цикл A1 <-> B1, у який входить Z1
        formula(graph, "B1", "A1");
        formula(graph, "Z1", "Y1");          // живить цикл
        formula(graph, "C1", "B1");          // залежить від циклу
        RecalcPlan plan = graph.plan(List.of(key("Y1")));
        assertThat(cyclic(plan)).containsExactlyInAnyOrder(key("A1"), key("B1"));
        List<CellRef> order = order(plan);
        assertThat(order.indexOf(key("Z1"))).isLessThan(order.indexOf(key("A1")));
        assertThat(order.indexOf(key("B1"))).isLessThan(order.indexOf(key("C1")));
        assertThat(order.indexOf(key("A1"))).isLessThan(order.indexOf(key("C1")));
    }

    @Test
    void breakingACycleMakesTheCellsOrdinaryAgain() {
        DependencyGraph graph = new DependencyGraph();
        formula(graph, "A1", "B1");
        formula(graph, "B1", "A1");
        graph.removeFormula(key("B1"));
        RecalcPlan plan = graph.plan(List.of(key("B1")));
        assertThat(order(plan)).containsExactly(key("A1"));
        assertThat(cyclic(plan)).isEmpty();
    }

    @Test
    void twoIndependentCyclesAreBothMarked() {
        DependencyGraph graph = new DependencyGraph();
        formula(graph, "A1", "A1");
        formula(graph, "C1", "D1");
        formula(graph, "D1", "C1");
        assertThat(cyclic(graph.plan(List.of(key("A1"), key("C1"))))).containsExactlyInAnyOrder(key("A1"), key("C1"), key("D1"));
    }

    @Test
    void aVeryLongChainDoesNotOverflowTheStack() {
        DependencyGraph graph = new DependencyGraph();
        int n = 50_000;
        for (int row = 2; row <= n; row++) {
            graph.setFormula(key("S", "A" + row), List.of(dep("A" + (row - 1))), false);
        }
        RecalcPlan plan = graph.plan(List.of(key("A1")));
        assertThat(plan.steps()).hasSize(n - 1);
        assertThat(plan.steps().get(0).cell()).isEqualTo(key("A2"));
        assertThat(plan.steps().get(n - 2).cell()).isEqualTo(key("A" + n));
    }

    @Test
    void theOrderOfCellsInsideACycleIsDeterministicWhereverTheTraversalStarts() {
        List<String> ring = List.of("B3", "A5", "C2", "A1", "D1", "B1");
        List<CellRef> sorted = List.of(key("A1"), key("B1"), key("D1"), key("C2"), key("B3"), key("A5"));
        for (String start : ring) {
            DependencyGraph graph = new DependencyGraph();
            for (int i = 0; i < ring.size(); i++) {
                formula(graph, ring.get(i), ring.get((i + 1) % ring.size()));
            }
            assertThat(order(graph.plan(List.of(key(start))))).as("початок %s", start).containsExactlyElementsOf(sorted);
        }
    }

    @Test
    void cellsOfACycleAreOrderedBySheetFirst() {
        DependencyGraph graph = new DependencyGraph();
        graph.setFormula(key("B", "A1"), List.of(dep("A", "A1")), false);
        graph.setFormula(key("A", "A1"), List.of(dep("B", "A1")), false);
        assertThat(order(graph.plan(List.of(key("B", "A1"))))).containsExactly(key("A", "A1"), key("B", "A1"));
        assertThat(key("A", "B2").toString()).isEqualTo("A!B2");
    }

    /** Наростаючі підсумки: правка останнього рядка перевіряє лише діапазони, що його охоплюють, і не росте з розміром. */
    @Test
    void lookingUpTheDependentsOfTheLastRowOfRunningTotalsExaminesOnlyTheRangesThatCoverIt() {
        long[] examined = new long[3];
        int[] sizes = {500, 2000, 8000};
        for (int s = 0; s < sizes.length; s++) {
            DependencyGraph graph = new DependencyGraph();
            for (int row = 1; row <= sizes[s]; row++) {
                graph.setFormula(key("B" + row), List.of(dep("A1:A" + row)), false);
            }
            graph.resetRangesExamined();
            assertThat(graph.directDependents(key("A" + sizes[s]))).containsExactly(key("B" + sizes[s]));
            examined[s] = graph.rangesExamined();
        }
        assertThat(examined).containsExactly(1, 1, 1);
    }

    @Test
    void dependentsThroughRangesMatchAScanOfEveryRegisteredRangeAfterRandomRegistrationsAndRemovals() {
        java.util.Random random = new java.util.Random(7);
        DependencyGraph graph = new DependencyGraph();
        java.util.Map<String, List<Dependency>> registered = new java.util.LinkedHashMap<>();
        for (int step = 0; step < 400; step++) {
            String formula = "Z" + (1 + random.nextInt(40));
            if (random.nextInt(5) == 0) {
                graph.removeFormula(key(formula));
                registered.remove(formula);
                continue;
            }
            int c1 = random.nextInt(4);
            int r1 = 1 + random.nextInt(30);
            String range = "ABCD".charAt(c1) + "" + r1 + ":" + "ABCD".charAt(c1 + random.nextInt(4 - c1)) + (r1 + random.nextInt(31 - r1));
            List<Dependency> dependencies = List.of(dep(range), dep("Other", range));
            graph.setFormula(key(formula), dependencies, false);
            registered.put(formula, dependencies);
            for (int probe = 0; probe < 5; probe++) {
                var cell = key("ABCD".charAt(random.nextInt(4)) + "" + (1 + random.nextInt(32)));
                java.util.Set<formulaengine.ref.CellRef> expected = new java.util.HashSet<>();
                registered.forEach((name, list) -> list.forEach(d -> {
                    if (d.sheet().equals(cell.sheet()) && d.range().contains(cell.address())) {
                        expected.add(key(name));
                    }
                }));
                assertThat(graph.directDependents(cell)).containsExactlyInAnyOrderElementsOf(expected);
            }
        }
    }

    @Test
    void rangesOverTheWholeHeightOfTheGridAreIndexedAndForgotten() {
        DependencyGraph graph = new DependencyGraph();
        formula(graph, "C1", "A1:B1048576");
        assertThat(graph.directDependents(key("B1048576"))).containsExactly(key("C1"));
        assertThat(graph.directDependents(key("A1"))).containsExactly(key("C1"));
        assertThat(graph.directDependents(key("C5"))).isEmpty();
        graph.removeFormula(key("C1"));
        assertThat(graph.directDependents(key("A1"))).isEmpty();
        assertThat(graph.directDependents(key("B1048576"))).isEmpty();
    }

    @Test
    void aCellOutsideARangeExaminesNoRangeAndACellInsideExaminesOnlyThatRange() {
        DependencyGraph graph = new DependencyGraph();
        graph.setFormula(key("B1"), List.of(dep("A100:A200")), false);
        graph.setFormula(key("B2"), List.of(dep("A101:A201")), false);
        for (int row = 1; row <= 300; row++) {
            graph.resetRangesExamined();
            Set<CellRef> found = graph.directDependents(key("A" + row));
            if (row < 100 || row > 201) {
                assertThat(found).as("A%d лежить поза обома діапазонами", row).isEmpty();
                assertThat(graph.rangesExamined()).as("A%d: жоден діапазон не розглядається", row).isZero();
            } else {
                assertThat(found).as("A%d", row).isNotEmpty();
                assertThat(graph.rangesExamined()).as("A%d: розглядаються лише діапазони, що її охоплюють", row).isLessThanOrEqualTo(2);
            }
        }
    }

    /** Після зняття всіх формул граф не тримає жодного запису: ні порожніх множин залежних, ні вузлів індексу діапазонів. */
    @Test
    void aGraphWhoseFormulasAreAllRemovedRetainsNothing() {
        DependencyGraph graph = new DependencyGraph();
        assertThat(graph.retainedEntries()).isZero();
        graph.setFormula(key("B1"), List.of(dep("A1"), dep("C1:C3"), dep("D1:D500000")), true);
        graph.setFormula(key("B2"), List.of(dep("A1"), dep("C1:C3")), false);
        assertThat(graph.retainedEntries()).isPositive();
        graph.removeFormula(key("B1"));
        assertThat(graph.retainedEntries()).as("B2 ще тримає A1 і C1:C3").isPositive();
        graph.removeFormula(key("B2"));
        assertThat(graph.retainedEntries()).isZero();
    }

    @Test
    void replacingAFormulaWithOtherDependenciesLeavesNoTraceOfTheOldOnes() {
        DependencyGraph graph = new DependencyGraph();
        graph.setFormula(key("B1"), List.of(dep("A1"), dep("C1:C3")), false);
        graph.setFormula(key("B1"), List.of(dep("A2")), false);
        DependencyGraph fresh = new DependencyGraph();
        fresh.setFormula(key("B1"), List.of(dep("A2")), false);
        assertThat(graph.retainedEntries()).isEqualTo(fresh.retainedEntries());
    }

    /** Вузли індексу діапазонів, що покривали видалений діапазон, зникають, поки інший діапазон аркуша ще живий. */
    @Test
    void removingOneRangeClearsItsIndexNodesWhileAnotherRangeOfTheSheetSurvives() {
        DependencyGraph graph = new DependencyGraph();
        graph.setFormula(key("B2"), List.of(dep("C1:C3")), false);
        graph.setFormula(key("B1"), List.of(dep("D1:D500000"), dep("E7:F9")), false);
        graph.removeFormula(key("B1"));
        DependencyGraph fresh = new DependencyGraph();
        fresh.setFormula(key("B2"), List.of(dep("C1:C3")), false);
        assertThat(graph.retainedEntries()).isEqualTo(fresh.retainedEntries());
    }

    /** Лічильник записів складається з усіх своїх частин: одна формула з точковою й діапазонною залежністю тримає рівно 9 записів. */
    @Test
    void theRetainedEntryCountAddsUpEveryIndexPart() {
        DependencyGraph graph = new DependencyGraph();
        graph.setFormula(key("B1"), List.of(dep("A1"), dep("C1:C3")), true);
        // формула 1 + позначка «==» 1 + точка 1 + аркуш у діапазонах 1 + індекс аркуша 1 + діапазон 1
        // + вузли дерева діапазонів для рядків 1..3 (два вузли: [1..2] і [3]) 2 + порядок додавання 1
        assertThat(graph.retainedEntries()).isEqualTo(9);
    }

    @Test
    void aCellListedTwiceAmongTheChangedOnesIsExpandedOnlyOnce() {
        DependencyGraph graph = new DependencyGraph();
        graph.setFormula(key("C1"), List.of(dep("A1:A2")), false);
        graph.resetRangesExamined();
        graph.plan(List.of(key("A1")));
        long once = graph.rangesExamined();
        graph.resetRangesExamined();
        graph.plan(List.of(key("A1"), key("A1")));
        assertThat(graph.rangesExamined()).as("повтор у списку змінених не збільшує роботи").isEqualTo(once);
    }
}
