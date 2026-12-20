// Return asynchronously via a per-request slot. No injected native interface.
(action, key) => {
  const info = { secure: isSecureContext, visibility: document.visibilityState }
  async function probe() {
    if(action==="browser_performance"){
      const n=performance.getEntriesByType("navigation")[0]
      Object.assign(info,{loadMs:n?.loadEventEnd || null, domReadyMs:n?.domContentLoadedEventEnd || null,
        ttfbMs:n?.responseStart || null, resources:performance.getEntriesByType("resource").length,rafHz:null})
      if(document.hidden) return
      await new Promise(resolve=>{
        let start,frames=0,id
        const finish=()=>{cancelAnimationFrame(id);clearTimeout(timeout);resolve()}
        const timeout=setTimeout(finish,1600)
        function sample(t){
          if(document.hidden) return finish()
          if(start===undefined) start=t
          else frames++
          if(t-start>=650) { info.rafHz=Math.round(frames*1000/(t-start));finish() }
          else id=requestAnimationFrame(sample)
        }
        id=requestAnimationFrame(sample)
      })
      return
    }
    info.webgpu=!!navigator.gpu
    info.adapter=false
    info.computePassed=null
    if(action==="browser_gpu_info"){
      const gl=document.createElement("canvas").getContext("webgl2")
      info.webgl2=!!gl
      gl?.getExtension("WEBGL_lose_context")?.loseContext()
    }
    if(!navigator.gpu)return
    const adapter=await navigator.gpu.requestAdapter()
    if(!adapter)return
    info.adapter=true
    info.vendor=adapter.info?.vendor || null
    info.architecture=adapter.info?.architecture || null
    info.fallback=adapter.info?.isFallbackAdapter ?? adapter.isFallbackAdapter ?? null
    info.maxTextureDimension2D=adapter.limits.maxTextureDimension2D
    if(action!=="browser_gpu_test")return
    const device=await adapter.requestDevice()
    try {
      const out=device.createBuffer({size:4,usage:GPUBufferUsage.STORAGE|GPUBufferUsage.COPY_SRC})
      const read=device.createBuffer({size:4,usage:GPUBufferUsage.MAP_READ|GPUBufferUsage.COPY_DST})
      const module=device.createShaderModule({code:`
        @group(0) @binding(0) var<storage,read_write> result: array<u32>;
        @compute @workgroup_size(1) fn main(){ result[0] = 6u * 7u; }
      `})
      const pipeline=await device.createComputePipelineAsync({layout:"auto",compute:{module,entryPoint:"main"}})
      const group=device.createBindGroup({layout:pipeline.getBindGroupLayout(0),entries:[{binding:0,resource:{buffer:out}}]})
      const encoder=device.createCommandEncoder(), pass=encoder.beginComputePass()
      pass.setPipeline(pipeline)
      pass.setBindGroup(0,group)
      pass.dispatchWorkgroups(1)
      pass.end()
      encoder.copyBufferToBuffer(out,0,read,0,4)
      device.queue.submit([encoder.finish()])
      await read.mapAsync(GPUMapMode.READ)
      info.value=new Uint32Array(read.getMappedRange())[0]
      info.computePassed=info.value===42
      read.unmap()
    } finally { device.destroy() }
  }
  window[key]=null
  probe().catch(e=>{info.error=e?.name || "ProbeError"}).finally(()=>{
    if(Object.hasOwn(window,key))window[key]=JSON.stringify(info)
  })
}
