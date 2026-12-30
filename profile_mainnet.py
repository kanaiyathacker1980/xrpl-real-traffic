import json,urllib.request,collections,concurrent.futures as cf,time,sys
U=['https://s2.ripple.com:51234/','https://xrplcluster.com/']
def rpc(m,p):
    err=None
    for k in range(4):
        try:
            r=urllib.request.Request(U[k%2],data=json.dumps({'method':m,'params':[p]}).encode(),headers={'Content-Type':'application/json','User-Agent':'xrpl-real-traffic'})
            q=json.load(urllib.request.urlopen(r,timeout=40))['result']
            if q.get('status')=='success' or 'ledger' in q: return q
            err=q.get('error')
        except Exception as e: err=repr(e)
        time.sleep(1+k)
    raise RuntimeError(err)
L=int(rpc('ledger',{'ledger_index':'validated'})['ledger_index']); now=rpc('ledger',{'ledger_index':L})['ledger']['close_time']
a=rpc('ledger',{'ledger_index':L-20000})['ledger']['close_time']; iv=(now-a)/20000; day=int(86400/iv); N=288
idx=[L-round(i*day/N) for i in range(N)]
MODES={0x10000:'ALLORNOTHING',0x20000:'ONLYONE',0x40000:'UNTILFAILURE',0x80000:'INDEPENDENT'}
OFFER={0x10000:'passive',0x20000:'ioc',0x40000:'fok',0x80000:'sell'}
def spec(y,result,applied):
    """One line that says what a transaction looked like, without who sent it."""
    k=y['TransactionType']; f=y.get('Flags',0); s=[]
    if k=='Batch':
        inner=[z['RawTransaction']['TransactionType'] for z in y['RawTransactions']]
        s=[next((v for b,v in MODES.items() if f&b),'?'),'+'.join(inner),'applied' if applied else 'nothing','cosigned' if 'BatchSigners' in y else 'own']
    if k=='OfferCreate': s=['+'.join([v for b,v in OFFER.items() if f&b]+(['replace'] if 'OfferSequence' in y else [])) or 'plain']
    if k=='Payment':
        a=y.get('Amount',y.get('DeliverMax')); s=['+'.join(['xrp' if isinstance(a,str) else 'token']+[t for t in ('Paths','SendMax','DestinationTag','Memos') if t in y]+(['self'] if y['Account']==y['Destination'] else [])+(['partial'] if f&0x20000 else []))]
    return '|'.join([k,result]+s)
def get(i):
    try: return i,rpc('ledger',{'ledger_index':i,'transactions':True,'expand':True})['ledger']
    except Exception as e: return i,repr(e)
with cf.ThreadPoolExecutor(3) as ex: R=list(ex.map(get,idx))
bad=[r for r in R if isinstance(r[1],str)]; R=[r for r in R if not isinstance(r[1],str)]
specs=collections.Counter(); c=collections.Counter(); res=collections.Counter(); per=[]; inner=collections.Counter(); pay=collections.Counter(); share=[]; innerApplied=collections.Counter(); sub=collections.Counter(); acct=collections.Counter()
for i,l in R:
    t=l['transactions']; per.append(len(t)); p=0
    kids=collections.Counter((x.get('metaData') or x.get('meta') or {}).get('ParentBatchID') for x in t)
    for x in t:
        md=x.get('metaData') or x.get('meta') or {}; y=x.get('tx_json',x); k=y['TransactionType']; c[k]+=1; isin=bool(y.get('Flags',0)&0x40000000); (innerApplied if isin else sub)[k]+=1; specs[spec(y,md.get('TransactionResult','?'),kids[x.get('hash')])]+=0 if isin else 1; res[md.get('TransactionResult','?')]+=1; acct[y['Account']]+=1
        if k=='Payment':
            p+=1; amt=y.get('Amount',y.get('DeliverMax')); pay['xrp' if isinstance(amt,str) else 'token']+=1
            if 'Paths' in y or 'SendMax' in y: pay['cross-currency or paths']+=1
        if k=='Batch':
            for z in y.get('RawTransactions',[]): inner[z['RawTransaction']['TransactionType']]+=1
    share.append(100*p/max(1,len(t)))
n=sum(c.values()); per.sort(); share.sort()
print('interval',round(iv,3),'day ledgers',day,'sampled',len(R),'failed',len(bad),bad[:2]); print('from',R[-1][1].get('close_time_iso'),'to',R[0][1].get('close_time_iso'))
print('txs',n,'mean/ledger',round(n/len(R),1),'median',per[len(per)//2],'max',per[-1],'tps',round(n/len(R)/iv,1))
print([(k,v,round(100*v/n,1)) for k,v in c.most_common()]); print('payment share per ledger p10/p50/p90',[round(share[int(len(share)*q)],1) for q in (.1,.5,.9)])
s=sum(sub.values()); print('SUBMITTED (inner removed)',s,[(k,v,round(100*v/s,1)) for k,v in sub.most_common(12)]); print('APPLIED INNER',sum(innerApplied.values()),innerApplied.most_common(8)); print('inner of Batch',inner.most_common(8)); print('results',[(k,round(100*v/n,1)) for k,v in res.most_common(8)]); print(dict(pay)); print('accounts',len(acct),'top10 share',round(100*sum(v for _,v in acct.most_common(10))/n,1))
json.dump({'from':R[-1][1].get('close_time_iso'),'to':R[0][1].get('close_time_iso'),'sampled_ledgers':len(R),'in_ledger':c,'specs':{k:v for k,v in specs.most_common() if v},'submitted':sub,'inner_applied':innerApplied,'inner_in_batches':inner,'results':res,'per_ledger':per,'pay':pay},open(sys.argv[1],'w'))
