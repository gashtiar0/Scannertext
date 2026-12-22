import soundfile as sf
from kokoro_onnx import Kokoro
k=Kokoro('kokoro-v1.0.onnx','voices-v1.0.bin')
PT="Hey, listen to this! We have a brand new offer for you today, and it is really something special. Come and get yours now!"
for v in('am_michael','af_heart'):
    a,sr=k.create(PT,voice=v,speed=1.05,lang='en-us');sf.write(f'out/ref_{v}.wav',a,sr)
