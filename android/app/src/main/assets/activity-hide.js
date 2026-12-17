// A view preference only. Never stop a job or modify session history.
(() => {
  function startRange(text, now) {
    const n = text.match(/\d+/g)?.map(Number)
    if (!n?.length || n.length > 2) return null
    const hours = /ชม\.|hours?\b|\bh\b|\d+h\b/i.test(text)
    if (hours && n.length !== 2) return null
    const unit = hours ? 60000 : 1000
    const end = now - unit * (n.length === 2 ? n[0]*60+n[1] : n[0])
    return [end-unit-1500, end+1500]
  }
  function matches(a,b) {
    return a.name === b.name && a.range && b.range &&
      a.range[0] <= b.range[1] && b.range[0] <= a.range[1]
  }
  if (typeof window === "undefined") { module.exports = {startRange,matches}; return }
  if (window.ocActivityHide) return
  window.ocActivityHide = true
  const style = document.createElement("style")
  style.textContent = `
    [data-oc-muted] { display:none!important }
    .oc-hide-agent { color:#78baff;font:inherit;font-size:12px;background:transparent;border:0;padding:6px;min-height:36px;cursor:pointer }
    [data-slot=session-activity-end]:has(.oc-hide-agent) { display:flex!important;align-items:center;margin-inline-start:0!important }
    [data-oc-count] [data-slot=session-activity-summary] {display:none!important}
    [data-oc-count]::after {content:attr(data-oc-count);font-size:12px}
  `
  document.head.append(style)
  const hidden = new Map()
  function button(label,action) {
    const b=document.createElement("button")
    b.type="button"
    b.className="oc-hide-agent"
    b.textContent=label
    for (const type of ["pointerdown","pointerup","mousedown","mouseup","keydown","keyup"])
      b.addEventListener(type,e=>e.stopPropagation())
    b.onclick=e=>{e.preventDefault();e.stopPropagation();action()}
    return b
  }
  function sync() {
    const key=location.pathname
    const chips=[...document.querySelectorAll('[data-slot="session-activity-chip"]')].filter(x=>x.getClientRects().length)
    if (chips.length !== 1) return
    const chip=chips[0]
    const summary=chip.querySelector('[data-slot="session-activity-summary"]')?.textContent
    const panel=document.querySelector('[data-slot="session-activity-panel"][data-view="list"]')
    let state=hidden.get(key)
    if (state && (state.chip!==chip)) {
      hidden.delete(key)
      state=null
    }
    if (panel) {
      const rows=[...panel.querySelectorAll('[data-component="menu-v2-item"]')]
      const agents=[]
      for (const row of rows) {
        const end=row.querySelector('[data-slot="session-activity-end"]')
        const agent=row.querySelector('bdi')
        const label=row.querySelector('span[dir="auto"].truncate')
        const elapsed=end?.querySelector('[data-slot="session-activity-elapsed"]')
        if (!agent || !label || !elapsed) continue
        const item={name:agent.textContent+"\n"+label.textContent,range:startRange(elapsed.textContent,Date.now())}
        agents.push({row,item})
        if (!end.querySelector(".oc-hide-agent")) {
          const hide=button("ซ่อน",()=>{
            if (location.pathname!==key || !row.isConnected) return
            const entry={name:agent.textContent+"\n"+label.textContent,range:startRange(elapsed.textContent,Date.now())}
            if (!entry.range) return
            const current=hidden.get(key)
            hidden.set(key,{chip,summary:chip.querySelector('[data-slot="session-activity-summary"]')?.textContent,
              entries:[...(current?.entries || []),entry]})
            sync()
          })
          hide.title="ซ่อนจากรายการชั่วคราว งานยังคงสถานะเดิม"
          end.insertBefore(hide,end.querySelector('[data-slot="session-activity-stop"]'))
        }
      }
      const muted=new Set()
      if (state && rows.length) {
        state.entries=state.entries.filter(entry=>{
          const found=agents.filter(a=>matches(entry,a.item))
          if (found.length!==1) return false
          muted.add(found[0].row)
          return true
        })
        state.summary=summary
        state.count=rows.length-muted.size
        if (!muted.size) { hidden.delete(key); state=null }
      }
      for (const {row} of agents) {
        row.toggleAttribute("data-oc-muted",muted.has(row))
        row.inert=muted.has(row)
      }
      let restore=panel.querySelector("[data-oc-restore]")
      if (muted.size) {
        if (!restore) {
          restore=button("",()=>{hidden.delete(location.pathname);sync()})
          restore.dataset.ocRestore=""
          panel.prepend(restore)
        }
        const title="แสดงคืน "+muted.size+" รายการ · ซ่อนเฉพาะหน้าจอ"
        if (restore.textContent!==title) restore.textContent=title
      } else restore?.remove()
    }
    if (state?.entries.length && state.summary===summary) chip.dataset.ocCount="แสดง "+state.count+" · ซ่อน "+state.entries.length
    else chip.removeAttribute("data-oc-count")
    for (const [k,v] of hidden) if (!v.chip.isConnected) hidden.delete(k)
  }
  let frame
  new MutationObserver(()=>{
    if (!frame) frame=requestAnimationFrame(()=>{frame=0;sync()})
  }).observe(document.body,{childList:true,subtree:true,characterData:true})
  sync()
})()
