import { defineConfig, devices } from '@playwright/test'

// Real server + mock AI provider + the built web app (python -m dabir.dev), fresh data on every run.
const python = process.env.DABIR_PYTHON || (process.platform === 'win32' ? '..\\server\\.venv\\Scripts\\python.exe' : 'python')
const PORT = 8123

export default defineConfig({
  testDir: 'e2e',
  timeout: 30_000,
  retries: process.env.CI ? 1 : 0,
  use: { baseURL: `http://127.0.0.1:${PORT}`, trace: 'retain-on-failure' },
  projects: [
    { name: 'desktop', use: { ...devices['Desktop Chrome'] } },
    { name: 'iphone', use: { ...devices['iPhone 13'], browserName: 'chromium' } },
  ],
  webServer: {
    command: `${python} -m dabir.dev --reset --data e2e-data --port ${PORT} --mock-port 9123 --web dist`,
    url: `http://127.0.0.1:${PORT}/api/health`,
    reuseExistingServer: !process.env.CI,
    timeout: 60_000,
  },
})
