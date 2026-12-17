import { useEffect, useState } from 'preact/hooks'
import { api, ApiError } from '../api'
import { digits } from '../i18n'
import { useStore } from '../store'
import { Button, Modal, Notice, useT } from '../ui'

interface Pair { code: string; code_display: string; server: string; expires_at: string; payload: string; qr_svg: string }

/** QR + manual code for pairing. The SVG keeps its own integer pixel size: it is never scaled by CSS. */
export function PairingDialog({ path, onClose }: { path: string; onClose: () => void }) {
  const t = useT()
  const { lang } = useStore()
  const [pair, setPair] = useState<Pair | null>(null)
  const [error, setError] = useState('')
  const [now, setNow] = useState(Date.now())
  const load = () => api<Pair>(path, { method: 'POST' }).then(setPair, (e: ApiError) => setError(e.message))
  useEffect(() => { load() }, [])
  useEffect(() => { const id = setInterval(() => setNow(Date.now()), 5000); return () => clearInterval(id) }, [])
  const left = pair ? Math.ceil((Date.parse(pair.expires_at) - now) / 60000) : 0
  return (
    <Modal title={t('pairTitle')} onClose={onClose}>
      {error && <Notice kind="error">{error}</Notice>}
      {pair && (
        <div class="pair">
          <p>{t('pairSteps')}</p>
          {left > 0 ? (
            <div class="qr-box" data-testid="pair-qr" dangerouslySetInnerHTML={{ __html: pair.qr_svg }} />
          ) : (
            <Notice>{t('expired')}</Notice>
          )}
          <dl class="pair-facts">
            <dt>{t('serverAddress')}</dt><dd dir="ltr">{pair.server}</dd>
            <dt>{t('manualCode')}</dt><dd dir="ltr" class="code" data-testid="pair-code">{pair.code_display}</dd>
          </dl>
          <p class="muted">{left > 0 ? t('expiresIn', { m: digits(left, lang) }) : ''}</p>
          <Button onClick={() => { setPair(null); load() }}>{t('newCode')}</Button>
        </div>
      )}
    </Modal>
  )
}
