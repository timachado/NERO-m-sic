// Server-only prototype. Historical Vagalume search.php contract, pending live verification.
// Never distribute the API key in Android or expose upstream request URLs.
const norm = value => String(value ?? "").normalize("NFC").trim().replace(/ - Topic$/i,"").replace(/\s+/g," ").toLocaleLowerCase("pt-BR");
const clean = value => typeof value === "string" && value.trim() && value.length <= 20000 && !/[\u0000-\u0008\u000b\u000c\u000e-\u001f\u007f-\u009f\ufffd]/u.test(value);
export function parseVagalume(payload,title,artist) {
  if (payload?.type !== "exact" || norm(payload?.art?.name) !== norm(artist) || !Array.isArray(payload.mus)) return null;
  for (const row of payload.mus.slice(0,10)) {
    if (norm(row?.name) !== norm(title) || !clean(row?.text)) continue;
    let source;
    try { source = new URL(row.url); } catch { continue; }
    if (source.protocol !== "https:" || !["www.vagalume.com.br","vagalume.com.br"].includes(source.hostname) || source.username || source.password || source.port) continue;
    return {title:row.name,artist:payload.art.name,text:row.text,source:"Vagalume",sourceUrl:source.href,synced:false};
  }
  return null;
}
export async function lookupVagalume({title,artist,apiKey,fetchImpl=fetch}) {
  if (!apiKey || typeof apiKey !== "string") throw new Error("vagalume_not_configured");
  if (typeof title !== "string" || typeof artist !== "string" || !title.trim() || !artist.trim() || title.length>200 || artist.length>200) throw new Error("invalid_track");
  const url = new URL("https://api.vagalume.com.br/search.php");
  url.searchParams.set("art",artist.trim().replace(/ - Topic$/i,""));
  url.searchParams.set("mus",title.trim());
  url.searchParams.set("apikey",apiKey);
  try {
    const res = await fetchImpl(url,{redirect:"error",signal:AbortSignal.timeout(8000),headers:{Accept:"application/json"}});
    if (res.status===401||res.status===403) throw new Error("vagalume_access");
    if (res.status===429) throw new Error("vagalume_limit");
    if (res.status===404) return null;
    if (!res.ok || !res.body) throw new Error("vagalume_unavailable");
    const reader=res.body.getReader(); let size=0; const decoder=new TextDecoder("utf-8",{fatal:true}); let text="";
    try {
      for (;;) {
        const {done,value}=await reader.read(); if(done)break;
        size+=value.byteLength;
        if(size>262144)throw new Error("vagalume_invalid_response");
        text+=decoder.decode(value,{stream:true});
      }
      text+=decoder.decode();
      return parseVagalume(JSON.parse(text),title,artist);
    } finally { await reader.cancel().catch(()=>{}); reader.releaseLock(); }
  } catch (e) {
    // Never propagate provider URLs or exception bodies containing credentials.
    const allowed=["vagalume_access","vagalume_limit","vagalume_unavailable","vagalume_invalid_response"];
    throw new Error(allowed.includes(e?.message)?e.message:"vagalume_unavailable");
  }
}
