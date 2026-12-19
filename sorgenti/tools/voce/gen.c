#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include "sherpa-onnx/c-api/c-api.h"
int main(int argc, char**argv){
  const char*K="/home/claude/voci/kokoro-int8-multi-lang-v1_0/";
  int sid=atoi(argv[1]); int th=argc>2?atoi(argv[2]):1;
  char model[512],voices[512],tokens[512],data[512],lex[1024],dict[512];
  sprintf(model,"%smodel.int8.onnx",K);sprintf(voices,"%svoices.bin",K);sprintf(tokens,"%stokens.txt",K);
  sprintf(data,"%sespeak-ng-data",K);sprintf(lex,"%slexicon-us-en.txt,%slexicon-zh.txt",K,K);sprintf(dict,"%sdict",K);
  SherpaOnnxOfflineTtsConfig c; memset(&c,0,sizeof c);
  c.model.kokoro.model=model;c.model.kokoro.voices=voices;c.model.kokoro.tokens=tokens;c.model.kokoro.data_dir=data;
  c.model.kokoro.length_scale=1.0f;c.model.kokoro.lexicon=lex;c.model.kokoro.dict_dir=dict;c.model.kokoro.lang="it";
  c.model.num_threads=th;c.model.provider="cpu";c.max_num_sentences=1;
  const SherpaOnnxOfflineTts*t=SherpaOnnxCreateOfflineTts(&c); if(!t){fprintf(stderr,"no tts\n");return 1;}
  char line[4096];
  while(fgets(line,sizeof line,stdin)){
    line[strcspn(line,"\n")]=0; char*tab=strchr(line,'\t'); if(!tab)continue; *tab=0;
    const SherpaOnnxGeneratedAudio*a=SherpaOnnxOfflineTtsGenerate(t,tab+1,sid,1.0f);
    SherpaOnnxWriteWave(a->samples,a->n,a->sample_rate,line);
    SherpaOnnxDestroyOfflineTtsGeneratedAudio(a); printf("%s\n",line); fflush(stdout);
  }
  SherpaOnnxDestroyOfflineTts(t); return 0;}
