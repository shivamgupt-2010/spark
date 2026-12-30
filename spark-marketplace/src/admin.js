const token = document.querySelector('#token')
const status = document.querySelector('#status')
const list = document.querySelector('#apps')
const form = document.querySelector('#app-form')
const formTitle = document.querySelector('#form-title')
const cancel = document.querySelector('#cancel')

const setStatus = (message, danger = false) => {
  status.textContent = message
  status.className = danger ? 'danger' : 'muted'
}

const headers = () => ({
  Accept: 'application/json',
  Authorization: `Bearer ${token.value.trim()}`,
  'Content-Type': 'application/json'
})

const readApps = async () => {
  const response = await fetch('/admin/apps', { cache: 'no-store', headers: headers() })
  if (!response.ok) throw new Error(`Catalog failed (${response.status})`)
  return response.json()
}

const render = async () => {
  list.replaceChildren()
  const apps = await readApps()
  for (const app of apps) {
    const card = document.createElement('article')
    card.className = 'card'
    const title = document.createElement('h3')
    title.textContent = `${app.name} · ${app.versionName}`
    const detail = document.createElement('p')
    detail.className = 'muted'
    detail.textContent = `${app.packageName} · ${app.published ? 'published' : 'hidden'}`
    const edit = document.createElement('button')
    edit.type = 'button'; edit.textContent = 'Edit'
    edit.onclick = () => fill(app)
    const remove = document.createElement('button')
    remove.type = 'button'; remove.textContent = 'Delete'
    remove.onclick = async () => {
      if (!window.confirm('Delete this app version?')) return
      const response = await fetch(`/admin/apps/${encodeURIComponent(app.id)}`, { method: 'DELETE', headers: headers() })
      if (!response.ok) throw new Error(`Delete failed (${response.status})`)
      setStatus('Deleted'); await render()
    }
    card.append(title, detail, edit, remove); list.append(card)
  }
}

const fill = app => {
  for (const [key, value] of Object.entries(app)) {
    const field = form.elements.namedItem(key)
    if (!field) continue
    if (field.type === 'checkbox') field.checked = Boolean(value)
    else field.value = value ?? ''
  }
  formTitle.textContent = 'Edit app'; cancel.hidden = false
}

const clear = () => {
  form.reset(); form.elements.namedItem('id').value = ''
  formTitle.textContent = 'Add app'; cancel.hidden = true
}

document.querySelector('#load').onclick = async () => {
  try { await render(); setStatus('Loaded') } catch (error) { setStatus(error.message, true) }
}
cancel.onclick = clear
form.onsubmit = async event => {
  event.preventDefault()
  const data = Object.fromEntries(new FormData(form).entries())
  data.versionCode = Number(data.versionCode); data.sizeBytes = Number(data.sizeBytes); data.minimumSdk = Number(data.minimumSdk)
  data.published = form.elements.namedItem('published').checked
  const id = data.id; delete data.id
  try {
    const response = await fetch(id ? `/admin/apps/${encodeURIComponent(id)}` : '/admin/apps', {
      method: id ? 'PUT' : 'POST', headers: headers(), body: JSON.stringify(data)
    })
    if (!response.ok) throw new Error(`Save failed (${response.status})`)
    clear(); setStatus('Saved'); await render()
  } catch (error) { setStatus(error.message, true) }
}
