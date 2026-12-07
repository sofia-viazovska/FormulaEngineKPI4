# Розкладає розбіжності незалежного стенда (рядок: формула, LO=(тип, значення), LIB=(тип, значення)) за відхиленнями docs/deviations.md.
# Використання: python3 scripts/classify-lo-diffs.py diff.txt. Правила — за функцією й видом результату, а не поштучний розбір;
# клас «?» — те, що правила не покривають.
import sys, re, ast, collections
def parse(l):
    f, lo, lib = l.rstrip("\n").split("\t")
    return f, ast.literal_eval(lo[3:]), ast.literal_eval(lib[4:])
def fn(f):
    m = re.match(r"=([A-Z]+)\(", f); return m.group(1) if m else "OP"
def rule(f, lo, lib):
    fun = fn(f)
    if lo[0]=="E" and lo[1].startswith("Err:") and lib[0]=="E": return "DEV-36"
    if lo[0]=="Z" and lib[0]=="T" and lib[1]=="": return "артефакт: порожній рядок"
    if lo[0]=="N" and lib[0]=="N":
        try:
            x,y=float(lo[1]),float(lib[1])
            if abs(x-y)<=1e-13*max(abs(x),abs(y),1e-300): return "артефакт: 15 цифр LO"
        except: pass
    if fun in ("LARGE","SMALL") and lo[0]=="E" and lib[0]=="E": return "DEV-54"
    if fun in ("LARGE","SMALL"): return "DEV-40/57 (K-текст, логічні клітинки)"
    if fun=="DATE": return "DEV-62"
    if fun=="IF" and lib==("E","#VALUE!"): return "DEV-04"
    if lo[0]=="B" and lib[0]=="B": return "DEV-45/47"
    if lo[0]=="E" and lib[0]=="E": return "DEV-39/36 (інша помилка)"
    low=f.lower()
    logical_cell = re.search(r"\[\.C[1-8]\]|\[\.[A-Z]:\.[A-Z]\]|\[\.C1:\.C8\]|\[\.1:\.2\]", f) is not None
    text_true = '"true"' in low
    if text_true and lib[0]=="E" and lo[0]!="E": return "DEV-76 (текст TRUE як число)"
    if text_true and lo[0]=="E" and lib[0]=="B": return "DEV-41 (текст TRUE як логічне)"
    if fun in ("SUM","AVERAGE","MIN","MAX","MEDIAN","PRODUCT","COUNT") and lo[0]=="E" and lib[0]=="N": return "DEV-40 (текст-аргумент агрегата)"
    if fun=="OP" and f.startswith("=+"): return "DEV-71 (унарний плюс)"
    if fun=="FIND": return "DEV-52"
    if fun=="INDEX": return "DEV-61/75/48 (INDEX)"
    if fun in ("TRIM","LEFT","RIGHT","MID","SUBSTITUTE","REPT","UPPER","LOWER","LEN","OP","TRUE","FALSE","ROUND") and (lo[0] in "TNZ") and (lib[0] in "TN"): return "DEV-41/48 (логічне як текст/число)"
    if fun in ("SUM","AVERAGE","MIN","MAX","MEDIAN","PRODUCT","COUNT","SUMPRODUCT","COUNTIF","SUMIF","AVERAGEIF","MATCH","VLOOKUP","RANK","MAX","MIN") and logical_cell: return "DEV-57/37/49/69 (логічні клітинки, критерії)"
    if fun in ("SUMIF","AVERAGEIF","COUNTIF") : return "DEV-69/37"
    if fun in ("MATCH","VLOOKUP","RANK"): return "DEV-49/58/19"
    return "?"
c=collections.Counter(); ex=collections.defaultdict(list)
for l in open(sys.argv[1],encoding="utf-8"):
    f,lo,lib=parse(l); r=rule(f,lo,lib); c[r]+=1; ex[r].append(l.rstrip("\n"))
for r,n in c.most_common(): print(n,r)

