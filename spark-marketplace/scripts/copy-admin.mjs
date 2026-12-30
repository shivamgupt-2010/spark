import { mkdir, copyFile } from 'node:fs/promises'

await mkdir('dist', { recursive: true })
await copyFile('src/admin.html', 'dist/admin.html')
await copyFile('src/admin.js', 'dist/admin.js')
