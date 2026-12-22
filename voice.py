import sys,os,time,re,traceback
from pathlib import Path
log=[]
def say(*a):
    t=' '.join(map(str,a));print(t,flush=True);log.append(t);open('out/log.txt','w').write('\n'.join(log))
os.makedirs('out',exist_ok=True)
try:
    import numpy as np,soundfile as sf,torch
    from kokoro_onnx import Kokoro
    k=Kokoro('kokoro-v1.0.onnx','voices-v1.0.bin');PT="Hey, listen to this! We have a brand new offer for you today, and it is really something special. Come and get yours now!"
    for v in('am_michael','af_heart'):
        a,sr=k.create(PT,voice=v,speed=1.05,lang='en-us');sf.write(f'out/ref_{v}.wav',a,sr)
    W=Path('weights');say('weights',[p.name for p in W.iterdir()]);say((W/'infer.py').read_text()[:5000])
    sys.path[:0]=['CosyVoice','CosyVoice/third_party/Matcha-TTS','rega',str(W)]
    from huggingface_hub import snapshot_download
    base=snapshot_download('FunAudioLLM/Fun-CosyVoice3-0.5B-2512',ignore_patterns=['*.trt*','*fp16*','*.zip','asset/*'])
    ad=torch.load(W/'cosyvoice3_sorani_lora_refined_best.pt',map_location='cpu',weights_only=True);d=ad
    for q in('lora','state_dict','model','lora_state_dict'):
        if isinstance(d,dict) and isinstance(d.get(q),dict): d=d[q]
    ks=[x for x in d if isinstance(d[x],torch.Tensor)];say('adapter',len(ks),ks[:4],[tuple(d[x].shape) for x in ks[:4]])
    from cosyvoice.cli.cosyvoice import CosyVoice3
    cv=CosyVoice3(base,fp16=False);llm=cv.model.llm;mods=dict(llm.named_modules());used=0;pair={}
    for x in ks:
        m=re.match(r'(.*?)\.?(lora_A|lora_B|lora_down|lora_up)(\.default)?(\.weight)?$',x)
        if m: pair.setdefault(m[1],{})['A' if m[2] in('lora_A','lora_down') else 'B']=d[x].float()
    for n,p in pair.items():
        c=[q for q in(n,n.replace('base_model.model.',''),'llm.'+n,n.replace('llm.','',1)) if q in mods] or [q for q in mods if q.endswith(n)]
        if c and len(p)==2:
            with torch.no_grad(): m=mods[c[0]];m.weight+=(p['B']@p['A']).to(m.weight)*2
            used+=1
    say('merged',used,'of',len(pair));assert used==len(pair)>0
    fl=torch.load(W/'cosyvoice3_sorani_flow_best_step2300.pt',map_location='cpu',weights_only=True)
    for q in('model','state_dict','flow'):
        if isinstance(fl.get(q),dict): fl=fl[q];break
    r=cv.model.flow.load_state_dict({a:b for a,b in fl.items() if isinstance(b,torch.Tensor)},strict=False);say('flow',len(r.missing_keys),len(r.unexpected_keys));cv.model.flow.eval();llm.eval()
    from sorani.frontend import normalize_sorani_text as norm
    import sherpa_onnx,jiwer
    asr=sherpa_onnx.OfflineRecognizer.from_omnilingual_asr_ctc(model='voice-model.onnx',tokens='voice-tokens.txt',num_threads=4)
    def hear(a,sr): s=asr.create_stream();z=np.zeros(sr//3,'f');s.accept_waveform(sr,np.concatenate([z,a.astype('f'),z]));asr.decode_stream(s);return s.result.text
    flat=lambda s:re.sub(r'[^\w]','',s.replace('ك','ک').replace('ي','ی').replace('ى','ی'))
    LINES=['ئینتەرنێتت تەواو بوو؟','گرانە؟ خەمت نەبێت!','فەرموو! سیمکاردێکی نوێ.','لەگەڵ دوو مانگ ئینتەرنێت.','بە تەنها و تەنیا، حەڤدە هەزار!','ئێستا لە دوکانی مۆبایلی دووبرا.']
    from cosyvoice.utils.common import set_all_random_seed
    t0=time.time()
    for seed in range(5):
        for v in('am_michael','af_heart'):
            for i,l in enumerate(LINES):
                if time.time()-t0>2100: break
                try:
                    set_all_random_seed(seed*31+i);ps=[]
                    with torch.inference_mode():
                        for o in cv.inference_zero_shot(norm(l),'You are a helpful assistant.<|endofprompt|> '+PT,f'out/ref_{v}.wav',stream=False,text_frontend=False): ps.append(o['tts_speech'].cpu())
                    a=torch.cat(ps,1)[0].numpy();h=hear(a,cv.sample_rate);c=jiwer.cer(flat(norm(l)),flat(h) or 'x');sf.write(f'out/{v}_{i}_{seed}.wav',a,cv.sample_rate);say(v,i,seed,f'{len(a)/cv.sample_rate:.2f}s cer {c:.2f} at {time.time()-t0:.0f}',h)
                except Exception as e: say('ERR',v,i,seed,repr(e)[:300])
except Exception: say(traceback.format_exc()[-3500:])
