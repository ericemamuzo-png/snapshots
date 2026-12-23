import { DurableObject } from "cloudflare:workers";

const MAX_MESSAGE = 16 * 1024;
const MAX_ARTIFACT = 4 * 1024 * 1024;
const ARTIFACT_TTL = 5 * 60 * 1000;
const DEVICE_TTL = 12 * 60 * 60 * 1000;
const COMMAND_TTL = 30 * 1000;
const COMMANDS = new Set([
  "device.status","app.navigate","browser.open","browser.navigate","browser.reload",
  "browser.back","browser.forward","browser.set_viewport","browser.get_state",
  "browser.tap","browser.scroll","capture.viewport","capture.list","gallery.open"
]);
const json = (data, status=200, headers={}) => new Response(JSON.stringify(data), {
  status, headers: {"content-type":"application/json; charset=utf-8","cache-control":"no-store","x-content-type-options":"nosniff",...headers}
});
const bearer = request => {
  const value=request.headers.get("authorization")||"";
  return value.startsWith("Bearer ")?value.slice(7):"";
};
const equal = (a,b) => {
  if(typeof a!=="string"||typeof b!=="string"||!a||a.length!==b.length)return false;
  let diff=0; for(let i=0;i<a.length;i++)diff|=a.charCodeAt(i)^b.charCodeAt(i); return diff===0;
};
const hex = bytes => [...new Uint8Array(bytes)].map(x=>x.toString(16).padStart(2,"0")).join("");
const sha = async value => hex(await crypto.subtle.digest("SHA-256",new TextEncoder().encode(value)));
const uuid = () => crypto.randomUUID();
const readJson = async request => {
  const len=Number(request.headers.get("content-length")||0);
  if(len>MAX_MESSAGE) throw new Error("body_too_large");
  const raw=await request.text();
  if(raw.length>MAX_MESSAGE)throw new Error("body_too_large");
  let value;try{value=JSON.parse(raw);}catch{throw new Error("invalid_json");}
  if(!value||typeof value!=="object"||Array.isArray(value))throw new Error("invalid_json");
  return value;
};
const base64 = bytes => {
  let out=""; const chunk=0x8000;
  for(let i=0;i<bytes.length;i+=chunk)out+=String.fromCharCode(...bytes.subarray(i,i+chunk));
  return btoa(out);
};

export class PairingCode extends DurableObject {
  async fetch(request) {
    const url=new URL(request.url);
    if(request.method==="POST"&&url.pathname==="/create"){
      const body=await readJson(request);
      if(!Number.isSafeInteger(body.expires_at)||body.expires_at<=Date.now())return json({error:"invalid_expiry"},400);
      await this.ctx.storage.put("pairing",{expires_at:body.expires_at});
      return json({ok:true},201);
    }
    if(request.method==="POST"&&url.pathname==="/consume"){
      const pairing=await this.ctx.storage.get("pairing");
      await this.ctx.storage.delete("pairing");
      if(!pairing||pairing.expires_at<=Date.now())return json({error:"pairing_code_invalid_or_expired"},401);
      return json({ok:true});
    }
    return json({error:"not_found"},404);
  }
}

export class RateLimiter extends DurableObject {
  async fetch(request){
    const body=await readJson(request),now=Date.now(),windowMs=600000,max=10;
    const current=await this.ctx.storage.get("window");
    const state=!current||current.reset_at<=now?{count:0,reset_at:now+windowMs}:current;
    state.count+=1;await this.ctx.storage.put("window",state);
    return json({allowed:state.count<=max,remaining:Math.max(0,max-state.count),reset_at:state.reset_at},state.count<=max?200:429);
  }
}

export class DeviceSession extends DurableObject {
  constructor(ctx,env){super(ctx,env);this.pending=new Map();}
  async fetch(request){
    const url=new URL(request.url);
    if(request.method==="POST"&&url.pathname==="/_init"){
      const body=await readJson(request);
      if(typeof body.token_hash!=="string"||!Number.isSafeInteger(body.expires_at))return json({error:"invalid_init"},400);
      await this.ctx.storage.put("device",{token_hash:body.token_hash,expires_at:body.expires_at,revoked:false});
      return json({ok:true},201);
    }
    if(url.pathname==="/socket"&&request.headers.get("Upgrade")==="websocket"){
      const device=await this.ctx.storage.get("device");
      const tokenHash=await sha(bearer(request));
      if(!device||device.revoked||device.expires_at<=Date.now()||!equal(tokenHash,device.token_hash))return json({error:"device_unauthorized"},401);
      for(const existing of this.ctx.getWebSockets())existing.close(4002,"Replaced by a newer connection");
      const pair=new WebSocketPair();
      const client=pair[0],server=pair[1];
      this.ctx.acceptWebSocket(server);
      server.serializeAttachment({connected_at:Date.now()});
      return new Response(null,{status:101,webSocket:client});
    }
    const device=await this.ctx.storage.get("device");
    if(request.method==="POST"&&url.pathname==="/artifact"){
      if(!device||device.revoked||device.expires_at<=Date.now()||!equal(await sha(bearer(request)),device.token_hash))return json({error:"device_unauthorized"},401);
      if(request.headers.get("content-type")!=="image/jpeg")return json({error:"jpeg_required"},415);
      const reader=request.body?.getReader();if(!reader)return json({error:"empty_artifact"},400);
      const chunks=[];let total=0;while(true){const part=await reader.read();if(part.done)break;total+=part.value.length;if(total>MAX_ARTIFACT){await reader.cancel();return json({error:"invalid_artifact_size"},413);}chunks.push(part.value);}
      const bytes=new Uint8Array(total);let offset=0;for(const chunk of chunks){bytes.set(chunk,offset);offset+=chunk.length;}
      if(!bytes.length)return json({error:"invalid_artifact_size"},413);
      const now=Date.now(),items=await this.ctx.storage.list({prefix:"artifact:"});
      const old=[];
      for(const [key,value] of items){if(value.expires_at<=now)await this.ctx.storage.delete(key);else old.push([key,value]);}
      old.sort((a,b)=>a[1].created_at-b[1].created_at);
      while(old.length>=5){const [key]=old.shift();await this.ctx.storage.delete(key);}
      const id=uuid(),expires=now+ARTIFACT_TTL;
      await this.ctx.storage.put("artifact:"+id,{bytes,expires_at:expires,created_at:now});
      return json({artifact_id:id,expires_at:expires,expires_in_seconds:300,bytes:bytes.length},201);
    }
    if(request.method==="POST"&&url.pathname==="/command"){
      const body=await readJson(request);
      const command=body.request;
      if(!command||typeof command.id!=="string"||!COMMANDS.has(command.command)||
        !Number.isSafeInteger(command.expires_at)||command.expires_at<=Date.now()||
        command.expires_at>Date.now()+COMMAND_TTL||!command.args||typeof command.args!=="object"||Array.isArray(command.args))
        return json({error:"command_rejected"},400);
      const sockets=this.ctx.getWebSockets();
      const socket=sockets.find(ws=>ws.readyState===1);
      if(!socket)return json({error:"device_offline"},409);
      if(this.pending.size>=8)return json({error:"too_many_pending_commands"},429);
      return await new Promise(resolve=>{
        const timer=setTimeout(()=>{this.pending.delete(command.id);resolve(json({error:"device_response_timeout"},504));},35000);
        this.pending.set(command.id,{timer,resolve});
        try{socket.send(JSON.stringify(command));}catch{clearTimeout(timer);this.pending.delete(command.id);resolve(json({error:"device_send_failed"},502));}
      });
    }
    if(request.method==="GET"&&url.pathname.startsWith("/artifact/")){
      const id=url.pathname.slice("/artifact/".length);
      if(!/^[0-9a-f-]{36}$/i.test(id))return json({error:"invalid_artifact_id"},400);
      const item=await this.ctx.storage.get("artifact:"+id);
      if(!item||item.expires_at<=Date.now()){await this.ctx.storage.delete("artifact:"+id);return json({error:"artifact_not_found_or_expired"},404);}
      return new Response(item.bytes,{headers:{"content-type":"image/jpeg","cache-control":"no-store","x-content-type-options":"nosniff"}});
    }
    if(request.method==="POST"&&url.pathname==="/revoke"){
      await this.ctx.storage.put("device",{...device,revoked:true});
      for(const ws of this.ctx.getWebSockets())ws.close(4001,"Device access revoked");
      for(const [id,p] of this.pending){clearTimeout(p.timer);p.resolve(json({error:"device_revoked"},401));this.pending.delete(id);}
      const items=await this.ctx.storage.list({prefix:"artifact:"});
      await this.ctx.storage.delete([...items.keys()]);
      return json({ok:true,revoked:true});
    }
    return json({error:"not_found"},404);
  }
  async webSocketMessage(_ws,message){
    if(typeof message!=="string"||message.length>MAX_MESSAGE)return;
    let result;try{result=JSON.parse(message);}catch{return;}
    if(!result||typeof result.id!=="string")return;
    const pending=this.pending.get(result.id);
    if(pending){clearTimeout(pending.timer);this.pending.delete(result.id);pending.resolve(json(result));}
  }
  async webSocketClose(ws,code,reason){
    try{ws.close(code>=1000&&code<5000&&![1004,1005,1006,1015].includes(code)?code:1000,reason||"");}catch{}
    for(const [id,p] of this.pending){clearTimeout(p.timer);this.pending.delete(id);p.resolve(json({error:"device_disconnected"},409));}
  }
  async webSocketError(_ws){ }
}

const relayCommand=async(env,deviceId,request)=>{
  const id=env.DEVICES.idFromName(deviceId);
  return env.DEVICES.get(id).fetch("https://device.internal/command",{method:"POST",headers:{"authorization":"Bearer "+env.RELAY_CONTROL_TOKEN,"content-type":"application/json"},body:JSON.stringify({request})});
};
const relayPair=async(env,code)=>{
  const hash=await sha(code),id=env.PAIRINGS.idFromName(hash);
  return env.PAIRINGS.get(id).fetch("https://pairing.internal/consume",{method:"POST"});
};
const toolDefs=[
 {name:"create_pairing_code",description:"Create a one-time five-minute pairing code for the Snapshots debug app.",inputSchema:{type:"object",properties:{},additionalProperties:false}},
 {name:"run_snapshots_command",description:"Run one allow-listed command on a paired Snapshots debug device. Commands expire within 30 seconds.",inputSchema:{type:"object",properties:{device_id:{type:"string"},command:{type:"string",enum:[...COMMANDS]},args:{type:"object"}},required:["device_id","command"],additionalProperties:false}},
 {name:"revoke_snapshots_device",description:"Revoke a paired device token and close its active connection.",inputSchema:{type:"object",properties:{device_id:{type:"string"}},required:["device_id"],additionalProperties:false}}
];
const mcpResult=(id,result)=>json({jsonrpc:"2.0",id,result});
const mcpError=(id,code,message)=>json({jsonrpc:"2.0",id,error:{code,message}});

export default {
 async fetch(request,env){
  const url=new URL(request.url),path=url.pathname;
  try{
   if(request.method==="GET"&&path==="/health")return json({ok:true,service:"snapshots-test-bridge",durable_state:true});
   if(request.method==="POST"&&path==="/v1/pairings"){
    if(!equal(bearer(request),env.RELAY_CONTROL_TOKEN))return json({error:"unauthorized"},401);
    const ip=request.headers.get("cf-connecting-ip")||"unknown";
    const limit=await env.LIMITERS.get(env.LIMITERS.idFromName("pair-create:"+ip)).fetch("https://limit.internal/check",{method:"POST",headers:{"content-type":"application/json"},body:"{}"});
    if(!limit.ok)return json({error:"rate_limited"},429);
    const code=String(crypto.getRandomValues(new Uint32Array(1))[0]%100000000).padStart(8,"0");
    const hash=await sha(code),id=env.PAIRINGS.idFromName(hash),expires=Date.now()+300000;
    await env.PAIRINGS.get(id).fetch("https://pairing.internal/create",{method:"POST",headers:{"content-type":"application/json"},body:JSON.stringify({expires_at:expires})});
    return json({pairing_code:code,expires_at:expires,expires_in_seconds:300},201);
   }
   if(request.method==="POST"&&path==="/v1/pairings/exchange"){
    const ip=request.headers.get("cf-connecting-ip")||"unknown";
    const limit=await env.LIMITERS.get(env.LIMITERS.idFromName("pair-exchange:"+ip)).fetch("https://limit.internal/check",{method:"POST",headers:{"content-type":"application/json"},body:"{}"});
    if(!limit.ok)return json({error:"rate_limited"},429);
    const body=await readJson(request),code=typeof body.code==="string"?body.code:"";
    if(!/^\d{8}$/.test(code))return json({error:"invalid_pairing_code"},400);
    const consumed=await relayPair(env,code);if(!consumed.ok)return consumed;
    const deviceId=uuid(),token=base64(crypto.getRandomValues(new Uint8Array(32))).replace(/=+$/,"").replace(/\+/g,"-").replace(/\//g,"_");
    const expires=Date.now()+DEVICE_TTL,device=env.DEVICES.get(env.DEVICES.idFromName(deviceId));
    await device.fetch("https://device.internal/_init",{method:"POST",headers:{"content-type":"application/json"},body:JSON.stringify({token_hash:await sha(token),expires_at:expires})});
    const socketUrl=new URL(request.url);socketUrl.protocol="wss:";socketUrl.pathname="/v1/device/socket/"+deviceId;
    return json({device_id:deviceId,device_token:token,expires_at:expires,expires_in_seconds:DEVICE_TTL/1000,websocket_path:"/v1/device/socket/"+deviceId,websocket_url:socketUrl.toString()},201);
   }
   const socketMatch=path.match(/^\/v1\/device\/socket\/([0-9a-f-]{36})$/i);
   if(socketMatch&&request.method==="GET"&&request.headers.get("Upgrade")==="websocket"){
    const stub=env.DEVICES.get(env.DEVICES.idFromName(socketMatch[1]));
    return stub.fetch("https://device.internal/socket",{headers:request.headers});
   }
   const artifactUpload=path.match(/^\/v1\/device\/artifacts\/([0-9a-f-]{36})$/i);
   if(artifactUpload&&request.method==="POST"){
    const stub=env.DEVICES.get(env.DEVICES.idFromName(artifactUpload[1]));
    return stub.fetch("https://device.internal/artifact",{method:"POST",headers:request.headers,body:request.body});
   }
   const commandMatch=path==="/v1/commands"&&request.method==="POST";
   if(commandMatch){
    if(!equal(bearer(request),env.RELAY_CONTROL_TOKEN))return json({error:"unauthorized"},401);
    const body=await readJson(request);
    if(typeof body.device_id!=="string"||!/^[0-9a-f-]{36}$/i.test(body.device_id)||!body.request||typeof body.request!=="object")return json({error:"invalid_request"},400);
    return relayCommand(env,body.device_id,body.request);
   }
   const artifactRead=path.match(/^\/v1\/devices\/([0-9a-f-]{36})\/artifacts\/([0-9a-f-]{36})$/i);
   if(artifactRead&&request.method==="GET"){
    if(!equal(bearer(request),env.RELAY_CONTROL_TOKEN))return json({error:"unauthorized"},401);
    const stub=env.DEVICES.get(env.DEVICES.idFromName(artifactRead[1]));
    return stub.fetch("https://device.internal/artifact/"+artifactRead[2],{headers:{"authorization":"Bearer "+env.RELAY_CONTROL_TOKEN}});
   }
   const revoke=path.match(/^\/v1\/devices\/([0-9a-f-]{36})\/revoke$/i);
   if(revoke&&request.method==="POST"){
    if(!equal(bearer(request),env.RELAY_CONTROL_TOKEN))return json({error:"unauthorized"},401);
    const stub=env.DEVICES.get(env.DEVICES.idFromName(revoke[1]));
    return stub.fetch("https://device.internal/revoke",{method:"POST",headers:{"authorization":"Bearer "+env.RELAY_CONTROL_TOKEN}});
   }
   if(path==="/mcp"&&request.method==="POST"){
    if(!equal(bearer(request),env.MCP_ACCESS_TOKEN))return json({error:"unauthorized"},401);
    if(request.headers.has("origin"))return json({error:"browser_origin_not_allowed"},403);
    const accept=request.headers.get("accept")||"";
    if(!accept.includes("application/json")||!accept.includes("text/event-stream"))return json({error:"mcp_accept_header_required"},406);
    if(!(request.headers.get("content-type")||"").toLowerCase().startsWith("application/json"))return json({error:"json_content_type_required"},415);
    const body=await readJson(request),id=body?.id;
    if(body?.jsonrpc!=="2.0"||typeof body.method!=="string")return mcpError(id,-32600,"Invalid JSON-RPC request.");
    if(body.method.startsWith("notifications/"))return new Response(null,{status:202});
    if(!Object.prototype.hasOwnProperty.call(body,"id"))return mcpError(null,-32600,"Request ID required.");
    if(body.method==="initialize")return mcpResult(id,{protocolVersion:"2025-06-18",capabilities:{tools:{listChanged:false}},serverInfo:{name:"snapshots-test-bridge",version:"0.2.0"}});
    if(body.method==="ping")return mcpResult(id,{});
    if(body.method==="tools/list")return mcpResult(id,{tools:toolDefs});
    if(body.method!=="tools/call")return mcpError(id,-32601,"Method not found.");
    const name=body.params?.name,args=body.params?.arguments||{};
    if(name==="create_pairing_code"){
      const ip=request.headers.get("cf-connecting-ip")||"unknown";
      const limit=await env.LIMITERS.get(env.LIMITERS.idFromName("pair-create:"+ip)).fetch("https://limit.internal/check",{method:"POST",headers:{"content-type":"application/json"},body:"{}"});
      if(!limit.ok)return mcpResult(id,{isError:true,content:[{type:"text",text:"Pairing creation rate limit reached."}]});
      const code=String(crypto.getRandomValues(new Uint32Array(1))[0]%100000000).padStart(8,"0");
      const expires=Date.now()+300000,hash=await sha(code);
      await env.PAIRINGS.get(env.PAIRINGS.idFromName(hash)).fetch("https://pairing.internal/create",{method:"POST",headers:{"content-type":"application/json"},body:JSON.stringify({expires_at:expires})});
      const result={pairing_code:code,expires_at:expires,expires_in_seconds:300};
      return mcpResult(id,{content:[{type:"text",text:JSON.stringify(result)}]});
    }
    if(name==="run_snapshots_command"){
      const deviceId=args.device_id,command=args.command,commandArgs=args.args||{};
      if(typeof deviceId!=="string"||!/^[0-9a-f-]{36}$/i.test(deviceId)||!COMMANDS.has(command)||!commandArgs||typeof commandArgs!=="object"||Array.isArray(commandArgs))return mcpResult(id,{isError:true,content:[{type:"text",text:"Invalid device ID, command or arguments."}]});
      const commandRequest={id:uuid(),command,expires_at:Date.now()+20000,args:commandArgs};
      const response=await relayCommand(env,deviceId,commandRequest),result=await response.json();
      const content=[{type:"text",text:JSON.stringify(result)}];
      const artifactId=result?.result?.artifact?.artifact_id;
      if(command==="capture.viewport"&&typeof artifactId==="string"&&/^[0-9a-f-]{36}$/i.test(artifactId)){
        const imageResponse=await env.DEVICES.get(env.DEVICES.idFromName(deviceId)).fetch("https://device.internal/artifact/"+artifactId,{headers:{"authorization":"Bearer "+env.RELAY_CONTROL_TOKEN}});
        if(imageResponse.ok){const bytes=new Uint8Array(await imageResponse.arrayBuffer());if(bytes.length<=MAX_ARTIFACT)content.push({type:"image",data:base64(bytes),mimeType:"image/jpeg"});}
      }
      return mcpResult(id,{content,isError:!response.ok});
    }
    if(name==="revoke_snapshots_device"){
      const deviceId=args.device_id;
      if(typeof deviceId!=="string"||!/^[0-9a-f-]{36}$/i.test(deviceId))return mcpResult(id,{isError:true,content:[{type:"text",text:"Valid device ID required."}]});
      const response=await env.DEVICES.get(env.DEVICES.idFromName(deviceId)).fetch("https://device.internal/revoke",{method:"POST",headers:{"authorization":"Bearer "+env.RELAY_CONTROL_TOKEN}});
      return mcpResult(id,{content:[{type:"text",text:JSON.stringify(await response.json())}],isError:!response.ok});
    }
    return mcpResult(id,{isError:true,content:[{type:"text",text:"Unknown tool."}]});
   }
   return json({error:"not_found"},404);
  }catch(error){return json({error:error.message==="body_too_large"?"body_too_large":"internal_error"},error.message==="body_too_large"?413:500);}
 }
};
