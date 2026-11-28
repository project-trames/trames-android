from pathlib import Path
from collections import Counter
import sys,json
sys.path.insert(0,'/Users/main/dev/trames/target/android-host/sdk/ndk/28.2.13676358/simpleperf')
from simpleperf_report_lib import ReportLib
summary={}
for name in ['geekbench-cpu.perf.data','geekbench-warm.perf.data']:
 lib=ReportLib();lib.SetRecordFile(name)
 dsos=Counter();symbols=Counter();threads=Counter();pcs=Counter();bases={}
 while lib.GetNextSample():
  sample=lib.GetCurrentSample();symbol=lib.GetSymbolOfCurrentSample()
  dsos[symbol.dso_name]+=sample.period;symbols[symbol.symbol_name]+=sample.period;threads[(sample.tid,sample.thread_comm)]+=sample.period
  if 'run_memory_frame' in symbol.symbol_name:
   pcs[symbol.vaddr_in_file]+=sample.period;bases[symbol.symbol_name]=[hex(symbol.symbol_addr),hex(symbol.symbol_len)]
 total=sum(dsos.values())
 report={'total_period_ns':total,'dso_percent':[(n,round(v/total*100,2)) for n,v in dsos.most_common(12)],'thread_percent':[(t,n,round(v/total*100,2)) for (t,n),v in threads.most_common(6)],'run_memory_frame_symbols':bases,'btree_lookup_loop_percent':round(sum(v for pc,v in pcs.items() if 0xb9e160<=pc<0xb9e200)/total*100,2),'run_memory_frame_top_pcs':[(hex(n),round(v/total*100,2)) for n,v in pcs.most_common(18)],'self_percent':[(n,round(v/total*100,2)) for n,v in symbols.most_common(30)]}
 summary[name]=report;lib.Close()
Path('profile-summary.json').write_text(json.dumps(summary,indent=2)+'\n')
for name,report in summary.items():
 print(name);print(json.dumps({k:v for k,v in report.items() if k not in ['self_percent','run_memory_frame_top_pcs']},indent=2));print('Hot PCs',report['run_memory_frame_top_pcs'][:8])
