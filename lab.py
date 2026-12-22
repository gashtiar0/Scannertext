import csv,tarfile,io,time,re,subprocess,sys,random,urllib.request,glob,os
import numpy as np, soundfile as sf
from huggingface_hub import hf_hub_download
import jiwer
def norm(s):
    s=re.sub('[\u200c\u200d\u200e\u200f\u0640\u064b-\u0652]','',s).replace('ك','ک').replace('ي','ی').replace('ى','ی')
    s=re.sub(r'ه(?!\w)','ە',s);return ' '.join(re.sub(r'[^\w\s]',' ',s).split())
out=[]
def say(*a):
    t=' '.join(map(str,a));print(t,flush=True);out.append(t)
tsv=hf_hub_download('google/fleurs','data/ckb_iq/test.tsv',repo_type='dataset');tar=hf_hub_download('google/fleurs','data/ckb_iq/audio/test.tar.gz',repo_type='dataset')
ref={r[1]:r[2] for r in csv.reader(open(tsv,encoding='utf-8'),delimiter='\t',quoting=csv.QUOTE_NONE)}
clips=[]
with tarfile.open(tar) as t:
    for m in t:
        n=os.path.basename(m.name)
        if n in ref: clips.append((n,sf.read(io.BytesIO(t.extractfile(m).read()),dtype='float32')))
random.seed(3);random.shuffle(clips);clips=clips[:80]
sec=sum(len(a)/sr for _,(a,sr) in clips);say('clips',len(clips),'seconds',int(sec))
def score(name,fn):
    t=time.time();h=[norm(fn(a,sr)) for _,(a,sr) in clips];d=time.time()-t;r=[norm(ref[n]) for n,_ in clips]
    ar=np.mean([sum('\u0600'<=c<='\u06ff' for c in x)/max(1,len(x.replace(' ',''))) for x in h])
    say(f'== {name}: WER {jiwer.wer(r,h):.3f} CER {jiwer.cer([x.replace(" ","") for x in r],[x.replace(" ","") for x in h]):.3f} speed {d/sec:.2f}x arabic-script {ar:.2f}')
    for i in(0,1,2):say(' ref',r[i][:110]);say(' got',h[i][:110])
    # short pieces, like spoken commands
    s=[fn(a[int(sr*2):int(sr*4.0)],sr) for _,(a,sr) in clips[:12]];say(' 2s pieces:',' | '.join(x.strip()[:30] for x in s))
import sherpa_onnx
B='https://github.com/k2-fsa/sherpa-onnx/releases/download/asr-models/'
for n in('300M','1B'):
    d=f'sherpa-onnx-omnilingual-asr-1600-languages-{n}-ctc-int8-2025-11-12'
    try:
        subprocess.run(f'curl -sfL {B}{d}.tar.bz2 | tar xj',shell=True,check=True)
        r=sherpa_onnx.OfflineRecognizer.from_omnilingual_asr_ctc(model=f'{d}/model.int8.onnx',tokens=f'{d}/tokens.txt',num_threads=4)
        def f(a,sr,r=r):
            s=r.create_stream();s.accept_waveform(sr,a);r.decode_stream(s);return s.result.text
        say(d,os.path.getsize(f'{d}/model.int8.onnx')>>20,'MB');score('omni '+n,f)
    except Exception as e: say('failed',n,repr(e)[:300])
import torch;from transformers import pipeline,AutoProcessor
for m in('Akashpb13/Central_kurdish_xlsr','roshna-omer/whisper-small-ku-ckb'):
    try:
        p=pipeline('automatic-speech-recognition',m,device='cpu');kw={'generate_kwargs':{'max_new_tokens':200}} if 'whisper' in m else {}
        score(m,lambda a,sr:p({'raw':a.copy(),'sampling_rate':sr},**kw)['text'])
    except Exception as e: say('failed',m,repr(e)[:300])
print('::notice title=lab::'+'\n'.join(out).replace('%','%25').replace('\n','%0A'))
