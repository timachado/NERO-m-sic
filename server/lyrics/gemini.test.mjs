import test from "node:test";
import assert from "node:assert/strict";
import {GEMINI_MODEL,validLyricWav,preserveTranscript,transcribeLyrics} from "./gemini.mjs";
function wav(){
 const a=new Uint8Array(32044),v=new DataView(a.buffer);
 for(const [i,s] of [[0,"RIFF"],[8,"WAVE"],[12,"fmt "],[36,"data"]])a.set(new TextEncoder().encode(s),i);
 for(const [i,n] of [[4,a.length-8],[16,16],[24,16000],[28,32000],[40,a.length-44]])v.setUint32(i,n,true);
 for(const [i,n] of [[20,1],[22,1],[32,2],[34,16]])v.setUint16(i,n,true);
 return a;
}
const response=text=>new Response(JSON.stringify({candidates:[{finishReason:"STOP",content:{parts:[{thought:true,text:"hidden"},{text}]}}]}));
test("canonical WAV only",()=>{
 assert.equal(validLyricWav(wav()),true);
 const a=wav();a[24]=0;assert.equal(validLyricWav(a),false);
});
test("formatting guard prevents replacing words",()=>{
 assert.equal(preserveTranscript("Meu verso aqui","Meu verso,\naqui."),"Meu verso,\naqui.");
 assert.equal(preserveTranscript("Meu verso aqui","Meu novo verso aqui"),"Meu verso aqui");
});
test("Gemini request shape and audio round trip",async()=>{
 let calls=0;
 const audio=wav();
 const fetcher=async(url,req)=>{
  calls++;
  assert.equal(url,"https://generativelanguage.googleapis.com/v1beta/models/"+GEMINI_MODEL+":generateContent");
  assert.equal(req.headers["x-goog-api-key"],"mock");
  assert.equal(req.redirect,"error");
  const data=JSON.parse(req.body);
  assert.equal(data.tools,undefined);
  if(calls===1){
   const part=data.contents[0].parts[1].inlineData;
   assert.equal(part.mimeType,"audio/wav");
   assert.deepEqual(Buffer.from(part.data,"base64"),Buffer.from(audio));
   return response("Meu verso aqui");
  }
  return response("Meu verso,\naqui.");
 };
 assert.deepEqual(await transcribeLyrics(audio,"mock",{format:true,fetcher}),{status:"transcript",text:"Meu verso,\naqui.",formatted:true});
 assert.equal(calls,2);
});
test("quota failure stops immediately with no fallback",async()=>{
 let calls=0;
 const result=await transcribeLyrics(wav(),"mock",{format:true,fetcher:async()=>{calls++;return new Response("",{status:429});}});
 assert.equal(result.status,"limit");assert.equal(calls,1);
});
test("access denied stops without a paid fallback",async()=>{
 let calls=0;
 const result=await transcribeLyrics(wav(),"mock",{format:true,fetcher:async()=>{calls++;return new Response("",{status:403});}});
 assert.equal(result.status,"access_unavailable");assert.equal(calls,1);
});
test("format quota failure preserves original transcript",async()=>{
 let calls=0;
 const result=await transcribeLyrics(wav(),"mock",{format:true,fetcher:async()=>++calls===1?response("Meu verso aqui"):new Response("",{status:429})});
 assert.deepEqual(result,{status:"transcript",text:"Meu verso aqui",formatted:false});
});
test("no invented transcript on blocked response",async()=>{
 const result=await transcribeLyrics(wav(),"mock",{fetcher:async()=>new Response(JSON.stringify({candidates:[{finishReason:"SAFETY"}]}))});
 assert.equal(result.status,"unavailable");
});
