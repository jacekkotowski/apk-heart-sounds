"""Summarises Eval output. Usage: score.py out.csv [out2.csv ...] (parts of one run are pooled)."""
import csv, sys, statistics as st
half = None
if sys.argv[1] in ('--odd', '--even'): half = sys.argv.pop(1) == '--odd'  # the reliability weights were fitted on even patient numbers
R = [r for f in sys.argv[1:] for r in csv.DictReader(open(f)) if half is None or (int(r['file'].split('_')[0]) % 2 == 1) == half]
rel = [r for r in R if r['reliable'] == 'true']
ann = [r for r in rel if float(r['trueRate']) > 0]
d = [abs(float(r['rate']) - float(r['trueRate'])) for r in ann]
N = len(R); pc = lambda a, b: f'{100*a/max(b,1):.0f}%'
swap = sum(0 <= float(r['segHit']) < .2 for r in ann)
print(f"n {N} | beats found {pc(len(rel),N)} | found AND rate within 5: {pc(sum(x<=5 for x in d),N)} | wrong by >10%: {pc(sum(x>.1*float(r['trueRate']) for x,r in zip(d,ann)),N)} | median err {st.median(d) if d else 0:.1f} | S1 marks right {pc(sum(float(r['segHit'])>=.8 for r in ann),N)} | swapped {pc(swap,N)}")
