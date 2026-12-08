package formulaengine.ui;

import formulaengine.ref.CellAddress;
import formulaengine.workbook.Sheet;
import formulaengine.workbook.Workbook;

/**
 * Демонстраційна книга для показу й ручного тестування: чотири аркуші, кілька сотень клітинок, формули між аркушами,
 * довгий ланцюжок залежностей, навмисні помилки й цикл. Усе, що тут рахується, рахує бібліотека; цей клас лише записує введення.
 */
final class Showcase {

    private static final String[][] PRICES = {
            {"Ноутбук", "Техніка", "32000"}, {"Телефон", "Техніка", "18000"}, {"Навушники", "Техніка", "2500"},
            {"Миша", "Техніка", "600"}, {"Стіл", "Меблі", "7500"}, {"Крісло", "Меблі", "5200"},
            {"Лампа", "Дім", "900"}, {"Книга", "Дім", "350"}};

    static final int ORDERS = 30;

    private Showcase() {
    }

    /** Книга з аркушами «Продажі», «Прайс», «Підсумок» і «Лабораторія». Початкові дані — одна операція журналу й одна версія. */
    static Workbook book() {
        Workbook book = new Workbook();
        Sheet sales = book.addSheet("Продажі");
        Sheet prices = book.addSheet("Прайс");
        Sheet summary = book.addSheet("Підсумок");
        Sheet lab = book.addSheet("Лабораторія");
        book.transaction("Початкові дані", () -> {
            prices(prices);
            sales(sales);
            summary(summary);
            laboratory(lab);
        });
        book.versions().save("Стартовий стан");
        return book;
    }

    private static void put(Sheet sheet, String address, String input) {
        sheet.setCell(CellAddress.of(address), input);
    }

    private static void prices(Sheet sheet) {
        String[] head = {"Товар", "Категорія", "Ціна"};
        for (int c = 0; c < head.length; c++) {
            put(sheet, (char) ('A' + c) + "1", head[c]);
        }
        for (int i = 0; i < PRICES.length; i++) {
            for (int c = 0; c < 3; c++) {
                put(sheet, (char) ('A' + c) + String.valueOf(i + 2), PRICES[i][c]);
            }
        }
    }

    /** 30 замовлень за 6 місяців: категорія й ціна беруться з прайсу через VLOOKUP, знижка залежить від кількості. */
    private static void sales(Sheet sheet) {
        String[] head = {"Місяць", "Товар", "Категорія", "К-сть", "Ціна", "Знижка, %", "Виручка", "Клас"};
        for (int c = 0; c < head.length; c++) {
            put(sheet, (char) ('A' + c) + "1", head[c]);
        }
        for (int row = 2; row <= ORDERS + 1; row++) {
            int product = (row * 5 + row / 3) % PRICES.length;
            put(sheet, "A" + row, String.valueOf(1 + (row - 2) / 5));
            put(sheet, "B" + row, PRICES[product][0]);
            put(sheet, "C" + row, "=VLOOKUP([.B" + row + "];[$Прайс.A2:.C9];2;FALSE())");
            put(sheet, "D" + row, String.valueOf(1 + (row * 7) % 14));
            put(sheet, "E" + row, "=VLOOKUP([.B" + row + "];[$Прайс.A2:.C9];3;FALSE())");
            put(sheet, "F" + row, "=IF([.D" + row + "]>=10;10;IF([.D" + row + "]>=5;5;0))");
            put(sheet, "G" + row, "=ROUND([.D" + row + "]*[.E" + row + "]*(1-[.F" + row + "]/100);2)");
            put(sheet, "H" + row, "=IF([.G" + row + "]>=20000;\"велика\";IF([.G" + row + "]>=5000;\"середня\";\"мала\"))");
        }
    }

    private static void summary(Sheet s) {
        String revenue = "[$Продажі.G2:.G31]";
        put(s, "A1", "Підсумок продажів");
        String[][] kpi = {
                {"Загальна виручка", "=SUM(" + revenue + ")"},
                {"Кількість замовлень", "=COUNT(" + revenue + ")"},
                {"Середня виручка", "=ROUND(AVERAGE(" + revenue + ");2)"},
                {"Медіана", "=MEDIAN(" + revenue + ")"},
                {"Найбільше замовлення", "=LARGE(" + revenue + ";1)"},
                {"Друге за величиною", "=LARGE(" + revenue + ";2)"},
                {"Третє за величиною", "=LARGE(" + revenue + ";3)"},
                {"Найменше", "=MIN(" + revenue + ")"},
                {"Великих замовлень", "=COUNTIF([$Продажі.H2:.H31];\"велика\")"},
                {"Валова виручка без знижок", "=SUMPRODUCT([$Продажі.D2:.D31];[$Продажі.E2:.E31])"},
                {"Віддано знижками", "=ROUND([.B12]-[.B3];2)"},
                {"Середня знижка, %", "=ROUND(AVERAGE([$Продажі.F2:.F31]);2)"}};
        for (int i = 0; i < kpi.length; i++) {
            put(s, "A" + (i + 3), kpi[i][0]);
            put(s, "B" + (i + 3), kpi[i][1]);
        }
        put(s, "A16", "За категоріями");
        put(s, "B16", "Виручка");
        put(s, "C16", "Частка");
        put(s, "D16", "Місце");
        String[] categories = {"Техніка", "Меблі", "Дім"};
        for (int i = 0; i < categories.length; i++) {
            int row = 17 + i;
            put(s, "A" + row, categories[i]);
            put(s, "B" + row, "=SUMIF([$Продажі.C2:.C31];[.A" + row + "];" + revenue + ")");
            put(s, "C" + row, "=ROUND([.B" + row + "]/[.$B$3]*100;1)&\"%\"");
            put(s, "D" + row, "=RANK([.B" + row + "];[.$B$17:.$B$19])");
        }
        put(s, "A21", "За місяцями");
        put(s, "B21", "Виручка");
        put(s, "C21", "Замовлень");
        for (int month = 1; month <= 6; month++) {
            int row = 21 + month;
            put(s, "A" + row, String.valueOf(month));
            put(s, "B" + row, "=SUMIF([$Продажі.A2:.A31];[.A" + row + "];" + revenue + ")");
            put(s, "C" + row, "=COUNTIF([$Продажі.A2:.A31];[.A" + row + "])");
        }
        put(s, "A29", "Найкращий місяць");
        put(s, "B29", "=INDEX([.A22:.A27];MATCH(MAX([.B22:.B27]);[.B22:.B27];0))");
        put(s, "A30", "Товар найбільшого замовлення");
        put(s, "B30", "=INDEX([$Продажі.B2:.B31];MATCH([.B7];" + revenue + ";0))");
        put(s, "A31", "Висновок");
        put(s, "B31", "=\"Найкращий місяць — \"&[.B29]&\", найбільше замовлення: \"&[.B30]&\" (\"&[.B7]&\")\"");
    }

    private static void laboratory(Sheet s) {
        put(s, "A1", "Лабораторія функцій");
        String[][] rows = {
                {"3", "Довжина тексту", "=LEN(\"Formula Engine\")"},
                {"4", "Верхній регістр", "=UPPER(\"привіт\")"},
                {"5", "Перші 4 символи", "=LEFT(\"Електронна таблиця\";4)"},
                {"6", "Останні 7 символів", "=RIGHT(\"Електронна таблиця\";7)"},
                {"7", "Середина", "=MID(\"Електронна таблиця\";11;7)"},
                {"8", "Позиція літери «т»", "=FIND(\"т\";\"Електронна таблиця\")"},
                {"9", "Друга заміна", "=SUBSTITUTE(\"a-b-c-d\";\"-\";\"+\";2)"},
                {"10", "Зайві пробіли", "=TRIM(\"  а   б  \")"},
                {"11", "Повтор", "=REPT(\"ab\";4)"},
                {"12", "Точне порівняння", "=EXACT(\"Excel\";\"excel\")"},
                {"13", "Склеювання", "=\"Разом: \"&(1+2)&\" шт.\""},
                {"15", "Округлення вгору", "=ROUNDUP(2.341;2)"},
                {"16", "Округлення до нуля", "=ROUNDDOWN(-2.9;0)"},
                {"17", "Ціла частина вниз", "=INT(-1.5)"},
                {"18", "Корінь з двох", "=SQRT(2)"},
                {"19", "Остача зі знаком дільника", "=MOD(-7;3)"},
                {"20", "Модуль", "=ABS(-12.5)"},
                {"21", "Дата з переповненням місяця", "=DATE(2026;14;1)"},
                {"22", "Точність 0.1+0.2", "=0.1+0.2"},
                {"24", "Умова", "=IF([.B20]>10;\"більше 10\";\"не більше\")"},
                {"25", "І та АБО", "=AND(TRUE();OR(FALSE();1))"},
                {"26", "Порожня клітинка?", "=ISBLANK([.B40])"},
                {"27", "Перехоплення помилки", "=ISERROR(1/0)"},
                {"29", "Ділення на нуль", "=1/0"},
                {"30", "Немає в прайсі", "=VLOOKUP(\"Телепорт\";[$Прайс.A2:.C9];3;FALSE())"},
                {"31", "Корінь з від'ємного", "=SQRT(-1)"},
                {"32", "Невідома функція", "=NOSUCH(1)"},
                {"33", "Помилка в аргументі", "=UPPER(1/0)"},
                {"34", "Цикл: ця клітинка залежить від наступної", "=[.B35]+1"},
                {"35", "…а та від цієї", "=[.B34]+1"}};
        for (String[] row : rows) {
            put(s, "A" + row[0], row[1]);
            put(s, "B" + row[0], row[2]);
        }
        // таблиця множення: змішані посилання $D3 і E$2 копіюються «Заповнити» без змін логіки
        put(s, "D1", "Таблиця множення");
        for (int i = 1; i <= 9; i++) {
            put(s, (char) ('E' + i - 1) + "2", String.valueOf(i));
            put(s, "D" + (i + 2), String.valueOf(i));
        }
        for (int r = 3; r <= 11; r++) {
            for (int c = 0; c < 9; c++) {
                String column = String.valueOf((char) ('E' + c));
                put(s, column + r, "=[.$D" + r + "]*[." + column + "$2]");
            }
        }
        // ланцюжок Фібоначчі: змініть O3 і весь стовпець перерахується
        put(s, "O1", "Фібоначчі (змініть O3)");
        put(s, "O3", "1");
        put(s, "O4", "1");
        for (int r = 5; r <= 27; r++) {
            put(s, "O" + r, "=[.O" + (r - 2) + "]+[.O" + (r - 1) + "]");
        }
    }
}
