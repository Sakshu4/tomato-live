import { useCallback, useEffect, useMemo, useState } from 'react'
import {
  ArrowRight,
  ArrowUpRight,
  Bike,
  Check,
  ChevronDown,
  CircleHelp,
  Clock3,
  Copy,
  ExternalLink,
  ForkKnife,
  MapPin,
  Navigation,
  Package,
  Plus,
  Radio,
  RefreshCw,
  ShieldCheck,
  Sparkles,
  Utensils,
  X,
} from 'lucide-react'
import './App.css'

type Actor = {
  id: string
  token: string
}

type RiderActor = Actor & {
  capacity: number
}

type Workspace = {
  riders: RiderActor[]
  restaurants: Actor[]
  customers: Actor[]
}

type Order = {
  id: string
  status: OrderStatus
  total: number
  rider_id?: string | null
}

type OrderStatus = 'PLACED' | 'ACCEPTED' | 'READY' | 'PICKED_UP' | 'DELIVERED' | 'CANCELLED'

type Offer = {
  offer_id: string
  order_id: string
}

type TrackingUpdate = {
  order_id: string
  status: OrderStatus
  rider_id: string | null
  lat: number | null
  lng: number | null
  eta_minutes: number | null
}

type ApiOptions = {
  token?: string
  method?: string
  body?: unknown
  signal?: AbortSignal
  headers?: Record<string, string>
}

const CITY = { lat: 37.7749, lng: -122.4194 }
const API_BASE = import.meta.env.VITE_API_BASE_URL ?? ''
const API_TARGET = API_BASE || import.meta.env.VITE_API_PROXY_TARGET
  || (import.meta.env.PROD ? window.location.origin : 'http://localhost:8080')
const PAYMENT_API_BASE = API_BASE || import.meta.env.VITE_API_PROXY_TARGET
  || (import.meta.env.PROD ? window.location.origin : undefined)
const API_TARGET_LABEL = API_TARGET.replace(/^https?:\/\//, '')
const STEPS: OrderStatus[] = ['PLACED', 'ACCEPTED', 'READY', 'PICKED_UP', 'DELIVERED']
const TODAY_LABEL = new Intl.DateTimeFormat('en-US', {
  weekday: 'long',
  month: 'short',
  day: '2-digit',
}).format(new Date()).toUpperCase()

async function api<T>(path: string, options: ApiOptions = {}): Promise<T> {
  const headers = new Headers({ Accept: 'application/json' })
  if (options.token) headers.set('Authorization', `Bearer ${options.token}`)
  if (options.body !== undefined) headers.set('Content-Type', 'application/json')
  Object.entries(options.headers ?? {}).forEach(([name, value]) => headers.set(name, value))

  const response = await fetch(`${API_BASE}${path}`, {
    method: options.method ?? 'GET',
    headers,
    body: options.body === undefined ? undefined : JSON.stringify(options.body),
    signal: options.signal,
  })

  if (!response.ok) {
    const payload = (await response.json().catch(() => null)) as
      | { message?: string; error?: string }
      | null
    throw new Error(payload?.message ?? payload?.error ?? `Request failed (${response.status})`)
  }

  if (response.status === 204) return undefined as T
  return (await response.json()) as T
}

function App() {
  const [workspace, setWorkspace] = useState<Workspace | null>(null)
  const [order, setOrder] = useState<Order | null>(null)
  const [selectedRiderId, setSelectedRiderId] = useState('')
  const [offers, setOffers] = useState<Offer[]>([])
  const [tracking, setTracking] = useState<TrackingUpdate | null>(null)
  const [notice, setNotice] = useState('')
  const [error, setError] = useState('')
  const [busy, setBusy] = useState('')
  const [apiOnline, setApiOnline] = useState<boolean | null>(null)
  const [commandCopied, setCommandCopied] = useState(false)
  const [pingCount, setPingCount] = useState(0)

  const selectedRider = useMemo(
    () => workspace?.riders.find((rider) => rider.id === selectedRiderId) ?? workspace?.riders[0],
    [selectedRiderId, workspace],
  )
  const customer = workspace?.customers[0]
  const restaurant = workspace?.restaurants[0]
  const trackingOrderId = order?.id
  const trackingCustomerToken = customer?.token
  const paymentCommand = order
    ? `python scripts\\pay_order.py --order-id ${order.id} --amount ${order.total.toFixed(2)}${PAYMENT_API_BASE ? ` --base-url ${PAYMENT_API_BASE}` : ''}`
    : ''

  const refreshOrder = useCallback(async () => {
    if (!order || !customer) return
    const refreshed = await api<Order>(`/api/orders/${order.id}`, { token: customer.token })
    setOrder(refreshed)
  }, [customer, order])

  const refreshOffers = useCallback(async () => {
    if (!selectedRider) return
    const result = await api<{ offers: Offer[] }>(`/api/riders/${selectedRider.id}/offers`, {
      token: selectedRider.token,
    })
    setOffers(result.offers)
  }, [selectedRider])

  useEffect(() => {
    const controller = new AbortController()
    api<{ status: string }>('/actuator/health', { signal: controller.signal })
      .then(() => setApiOnline(true))
      .catch(() => {
        if (!controller.signal.aborted) setApiOnline(false)
      })
    return () => controller.abort()
  }, [])

  useEffect(() => {
    if (!trackingOrderId || !trackingCustomerToken) return
    const controller = new AbortController()

    async function listenForTracking() {
      try {
        const response = await fetch(`${API_BASE}/api/orders/${trackingOrderId}/track`, {
          headers: { Authorization: `Bearer ${trackingCustomerToken}`, Accept: 'text/event-stream' },
          signal: controller.signal,
        })
        if (!response.ok || !response.body) {
          throw new Error(`Tracking connection failed (${response.status})`)
        }

        const reader = response.body.getReader()
        const decoder = new TextDecoder()
        let buffer = ''
        while (!controller.signal.aborted) {
          const { done, value } = await reader.read()
          if (done) break
          buffer += decoder.decode(value, { stream: true })
          const messages = buffer.split(/\r?\n\r?\n/)
          buffer = messages.pop() ?? ''
          for (const message of messages) {
            const dataLine = message.split(/\r?\n/).find((line) => line.startsWith('data:'))
            if (dataLine) {
              const update = JSON.parse(dataLine.slice(5).trim()) as TrackingUpdate
              setTracking(update)
              setOrder((current) => current
                ? { ...current, status: update.status, rider_id: update.rider_id ?? current.rider_id }
                : current)
            }
          }
        }
        reader.releaseLock()
      } catch (connectionError) {
        if (!controller.signal.aborted) {
          setError(connectionError instanceof Error ? connectionError.message : 'Tracking disconnected')
        }
      }
    }

    void listenForTracking()
    return () => controller.abort()
  }, [trackingCustomerToken, trackingOrderId])

  useEffect(() => {
    if (order?.status !== 'READY' || order.rider_id || !selectedRider) return
    const interval = window.setInterval(() => {
      void refreshOffers().catch((requestError: unknown) => {
        setError(requestError instanceof Error ? requestError.message : 'Unable to load rider offers')
      })
    }, 3000)
    return () => window.clearInterval(interval)
  }, [order?.rider_id, order?.status, refreshOffers, selectedRider])

  async function runAction(label: string, action: () => Promise<void>) {
    setError('')
    setNotice('')
    setBusy(label)
    try {
      await action()
    } catch (actionError) {
      setError(actionError instanceof Error ? actionError.message : 'Something went wrong')
    } finally {
      setBusy('')
    }
  }

  function createWorkspace() {
    return runAction('workspace', async () => {
      const actors = await api<Workspace>('/api/eval/actors', {
        method: 'POST',
        body: {
          riders: 3,
          restaurants: 1,
          customers: 1,
          near: CITY,
          rider_capacity: 2,
        },
      })
      setWorkspace(actors)
      setSelectedRiderId(actors.riders[0]?.id ?? '')
      setOrder(null)
      setOffers([])
      setTracking(null)
      setNotice('Demo workspace is ready. Your actors are connected to the live API.')
    })
  }

  function createOrder() {
    if (!workspace || !customer || !restaurant) return
    return runAction('order', async () => {
      const created = await api<Order>('/api/orders', {
        method: 'POST',
        token: customer.token,
        headers: { 'Idempotency-Key': `demo-${crypto.randomUUID()}` },
        body: {
          restaurant_id: restaurant.id,
          total: 28.5,
          delivery_lat: CITY.lat + 0.002,
          delivery_lng: CITY.lng - 0.001,
        },
      })
      setOrder(created)
      setOffers([])
      setTracking(null)
      setNotice('Order placed. Run the signed mock-payment command below to continue the real order flow.')
    })
  }

  function markReady() {
    if (!order || !restaurant) return
    return runAction('ready', async () => {
      const updated = await api<Order>(`/api/orders/${order.id}/status`, {
        method: 'POST',
        token: restaurant.token,
        body: { status: 'READY' },
      })
      setOrder(updated)
      setNotice('Restaurant marked the paid order ready. Dispatch is working in the background.')
    })
  }

  function acceptOffer(offer: Offer) {
    if (!selectedRider || !order) return
    return runAction('accept', async () => {
      await api<{ accepted: boolean }>(
        `/api/riders/${selectedRider.id}/offers/${offer.offer_id}/accept`,
        { method: 'POST', token: selectedRider.token, body: {} },
      )
      await refreshOrder()
      await refreshOffers()
      setNotice('Offer accepted. The customer tracking stream is updating from the backend.')
    })
  }

  function sendLocationPing() {
    if (!selectedRider) return
    return runAction('location', async () => {
      const point = pingCount % 2 === 0
        ? { lat: CITY.lat + 0.001, lng: CITY.lng - 0.0004 }
        : { lat: CITY.lat + 0.0005, lng: CITY.lng - 0.0001 }
      await api<{ updated: boolean }>(`/api/riders/${selectedRider.id}/location`, {
        method: 'POST',
        token: selectedRider.token,
        body: point,
      })
      setPingCount((count) => count + 1)
      setNotice('Rider location ping sent. The customer receives it through SSE.')
      if (order) await refreshOrder()
    })
  }

  function progressDelivery() {
    if (!order || !selectedRider || order.rider_id !== selectedRider.id) return
    return runAction('delivery', async () => {
      if (order.status === 'READY') {
        await api<Order>(`/api/orders/${order.id}/status`, {
          method: 'POST',
          token: selectedRider.token,
          body: { status: 'PICKED_UP' },
        })
      } else if (order.status === 'PICKED_UP') {
        await api<Order>(`/api/orders/${order.id}/status`, {
          method: 'POST',
          token: selectedRider.token,
          body: { status: 'DELIVERED' },
        })
      }
      await refreshOrder()
      setNotice(order.status === 'READY' ? 'Order picked up. The customer tracking stream has the update.' : 'Delivery complete. Thanks for taking good care.')
    })
  }

  async function copyPaymentCommand() {
    if (!paymentCommand) return
    try {
      await navigator.clipboard.writeText(paymentCommand)
      setCommandCopied(true)
      window.setTimeout(() => setCommandCopied(false), 1800)
    } catch {
      setError('Clipboard access is unavailable. Select and copy the command manually.')
    }
  }

  const statusIndex = order ? STEPS.indexOf(order.status) : -1
  const mapPoint = tracking?.lat != null && tracking.lng != null
    ? {
        x: Math.max(34, Math.min(286, 160 + (tracking.lng - CITY.lng) * 20000)),
        y: Math.max(32, Math.min(168, 102 - (tracking.lat - CITY.lat) * 20000)),
      }
    : { x: 170, y: 83 }
  const activityText = order
    ? order.status === 'DELIVERED'
      ? 'Delivered just now'
      : order.status === 'PICKED_UP'
        ? 'Rider is on the way'
        : order.status === 'READY' && order.rider_id
          ? 'Rider assigned · getting ready to leave'
          : order.status === 'READY'
            ? 'Restaurant is ready · finding a rider'
            : order.status === 'ACCEPTED'
              ? 'Payment confirmed · restaurant is preparing'
              : 'Waiting for signed payment confirmation'
    : 'Create a demo order to see the live journey'

  return (
    <div className="app-shell">
      <aside className="sidebar">
        <a className="brand" href="#top" aria-label="Tomato Live home">
          <span className="brand-mark"><span /></span>
          <span className="brand-copy"><strong>tomato</strong><small>LIVE OPERATIONS</small></span>
        </a>

        <div className="city-switcher">
          <span className="city-dot" />
          <span><small>DELIVERY ZONE</small><strong>San Francisco</strong></span>
          <ChevronDown size={15} />
        </div>

        <p className="nav-label">WORKSPACE</p>
        <nav className="side-nav" aria-label="Main navigation">
          <a className="nav-item active" href="#delivery-desk"><ForkKnife size={17} /><span>Dispatch desk</span><span className="nav-count">{order ? '01' : '—'}</span></a>
          <a className="nav-item" href="#order-panel"><Package size={17} /><span>Orders</span></a>
          <a className="nav-item" href="#rider-panel"><Bike size={17} /><span>Riders</span><span className="nav-count">{workspace?.riders.length ?? '—'}</span></a>
          <a className="nav-item" href="#live-track"><MapPin size={17} /><span>Live tracking</span></a>
        </nav>

        <div className="sidebar-note">
          <div className="note-top"><span className="note-spark"><Sparkles size={13} /></span><span>FIELD NOTE · 04</span></div>
          <p>Good deliveries start with the right handoff.</p>
          <span className="note-caption">One calm dispatch at a time.</span>
          <span className="note-stamp">T</span>
        </div>

        <div className="sidebar-bottom">
          <div className="api-health">
            <span className={`health-dot ${apiOnline ? 'online' : apiOnline === false ? 'offline' : ''}`} />
            <span><strong>{apiOnline ? 'API connected' : apiOnline === false ? 'API unavailable' : 'Checking API'}</strong><small>{API_TARGET_LABEL}</small></span>
            <ShieldCheck size={16} />
          </div>
          <a className="docs-link" href={`${API_BASE}/docs`} target="_blank" rel="noreferrer">
            API reference <ExternalLink size={13} />
          </a>
          <div className="operator">
            <div className="operator-avatar">S</div>
            <span><strong>Dispatch team</strong><small>City operations</small></span>
            <ChevronDown size={15} />
          </div>
        </div>
      </aside>

      <main className="main-content" id="top">
        <header className="topbar">
          <div className="breadcrumbs"><span>Workspace</span><span className="crumb-slash">/</span><strong>Dispatch desk</strong></div>
          <div className="topbar-right">
            <span className="date-chip"><span className="live-pulse" /> LIVE VIEW</span>
            <span className="topbar-date">{TODAY_LABEL}</span>
            <button className="icon-button" type="button" aria-label="Help"><CircleHelp size={18} /></button>
          </div>
        </header>

        <div className="page-wrap" id="delivery-desk">
          <section className="welcome-row">
            <div>
              <div className="eyebrow"><span className="eyebrow-line" />TODAY · LUNCH SERVICE</div>
              <h1>A little order.<br /><em>A lot of care.</em></h1>
              <p className="welcome-copy">The neighbourhood is hungry. Here’s your view of what’s moving.</p>
            </div>
            <button className="primary-button create-order-button" type="button" onClick={() => workspace ? void createOrder() : void createWorkspace()} disabled={Boolean(busy)}>
              {busy === 'workspace' ? <RefreshCw size={16} className="spin" /> : <Plus size={17} />}
              {workspace ? 'New demo order' : 'Open demo workspace'}
            </button>
          </section>

          {error && <div className="alert error-alert" role="alert"><X size={16} /><span>{error}</span><button type="button" onClick={() => setError('')} aria-label="Dismiss error"><X size={15} /></button></div>}
          {notice && <div className="alert success-alert" role="status"><Check size={16} /><span>{notice}</span><button type="button" onClick={() => setNotice('')} aria-label="Dismiss notice"><X size={15} /></button></div>}

          <section className="summary-grid" aria-label="Dispatch summary">
            <article className="metric-card metric-orders">
              <div className="metric-head"><span>ORDERS IN VIEW</span><span className="metric-icon tomato-icon"><Package size={16} /></span></div>
              <div className="metric-value">{order ? '01' : '00'}<span className="metric-trend"><ArrowUpRight size={13} /> TODAY</span></div>
              <div className="metric-foot">One good thing at a time.</div>
              <div className="metric-scribble">01</div>
            </article>
            <article className="metric-card">
              <div className="metric-head"><span>RIDERS NEARBY</span><span className="metric-icon olive-icon"><Bike size={16} /></span></div>
              <div className="metric-value">{workspace ? String(workspace.riders.length).padStart(2, '0') : '—'}<span className="metric-trend olive-trend"><span className="tiny-dot" /> ON THE CLOCK</span></div>
              <div className="metric-foot">Last ping · just now</div>
            </article>
            <article className="metric-card">
              <div className="metric-head"><span>AVG. HANDOFF</span><span className="metric-icon blue-icon"><Clock3 size={16} /></span></div>
              <div className="metric-value">{tracking?.eta_minutes ?? '—'}<span className="metric-unit">{tracking?.eta_minutes ? 'MIN ETA' : 'MINUTES'}</span></div>
              <div className="metric-foot">A little earlier is always lovely.</div>
            </article>
            <article className="metric-card">
              <div className="metric-head"><span>OPEN OFFERS</span><span className="metric-icon butter-icon"><Radio size={16} /></span></div>
              <div className="metric-value">{String(offers.length).padStart(2, '0')}<span className="metric-unit">WAITING</span></div>
              <div className="metric-foot">{offers.length ? 'An offer is ready for a rider.' : 'Nothing waiting in the rider inbox.'}</div>
            </article>
          </section>

          <section className="dispatch-hero">
            <div className="hero-copy">
              <div className="hero-kicker"><span className="hero-sun">✳</span> YOUR LITTLE CORNER OF THE CITY</div>
              <h2>{order ? 'One good delivery,' : 'Good afternoon,'}<br /><em>{order ? 'on its way.' : 'San Francisco.'}</em></h2>
              <p>{order ? activityText : 'A quiet moment before the next lovely lunch rush.'}</p>
              <div className="hero-foot"><span className="hero-status-dot" />{order ? order.status.replace('_', ' ') : 'READY WHEN YOU ARE'}<span className="hero-foot-line" /><span>SF · ZONE 01</span></div>
            </div>
            <div className="map-art" aria-label="Illustrated delivery route map">
              <div className="map-label map-label-top"><span className="map-label-dot" /> NORTH BEACH</div>
              <div className="map-label map-label-right">TELEGRAPH HILL</div>
              <svg className="city-map" viewBox="0 0 320 205" role="img" aria-label="Restaurant to rider route">
                <path d="M-14 50 C48 38 71 83 132 72 S224 21 338 41" className="road road-wide" />
                <path d="M-10 117 C48 102 96 134 146 116 S248 77 334 101" className="road road-wide" />
                <path d="M32 -10 C48 39 79 64 72 105 S82 164 96 220" className="road" />
                <path d="M139 -15 C120 35 145 66 141 104 S130 161 152 224" className="road" />
                <path d="M245 -10 C219 38 249 72 232 119 S223 179 248 220" className="road" />
                <path d="M5 174 C52 158 86 182 124 163 S217 137 302 160" className="road road-fine" />
                <path d="M14 82 C65 88 101 93 144 105 C181 115 207 129 285 115" className="route-shadow" />
                <path d="M14 82 C65 88 101 93 144 105 C181 115 207 129 285 115" className="route-line" />
                <circle cx="14" cy="82" r="13" className="map-restaurant-halo" />
                <circle cx="14" cy="82" r="5" className="map-restaurant" />
                <circle cx="285" cy="115" r="12" className="map-home-halo" />
                <path d="M285 108a7 7 0 0 0-7 7c0 5 7 12 7 12s7-7 7-12a7 7 0 0 0-7-7Zm0 9.5a2.5 2.5 0 1 1 0-5 2.5 2.5 0 0 1 0 5Z" className="map-home" />
                <g transform={`translate(${mapPoint.x} ${mapPoint.y})`}>
                  <circle r="17" className="map-rider-pulse" />
                  <circle r="10" className="map-rider-disc" />
                  <path d="M-4 0h8M-3-3l6 6" className="map-rider-mark" />
                </g>
              </svg>
              <div className="map-caption"><span className="caption-restaurant" /> RESTAURANT <span className="caption-divider">·</span><span className="caption-rider" /> RIDER <span className="caption-divider">·</span><span className="caption-home" /> HOME
              </div>
              <span className="map-coordinate">37°46'30.0"N · 122°25'10.0"W</span>
            </div>
            <div className="hero-corner-stamp">MADE<br />WITH<br />CARE</div>
          </section>

          <div className="section-heading" id="order-panel">
            <div><div className="eyebrow"><span className="eyebrow-line" />THE PASS</div><h2>Today’s handoff<span className="heading-period">.</span></h2></div>
            <button className="text-button" type="button" onClick={() => void runAction('refresh', async () => { await refreshOrder(); await refreshOffers() })} disabled={!order || Boolean(busy)}>
              <RefreshCw size={14} className={busy === 'refresh' ? 'spin' : ''} /> Refresh live data
            </button>
          </div>

          <section className="work-grid">
            <article className="order-card">
              <div className="card-topline">
                <span className="order-number">{order ? `ORDER · ${order.id.slice(0, 8).toUpperCase()}` : 'YOUR NEXT ORDER'}</span>
                <span className={`status-pill ${order ? `status-${order.status.toLowerCase()}` : 'status-empty'}`}><span />{order ? order.status.replace('_', ' ') : 'NO ORDER YET'}</span>
              </div>
              <div className="order-main">
                <div className="restaurant-avatar"><Utensils size={21} /><span className="restaurant-leaf">✳</span></div>
                <div className="restaurant-details"><h3>{order ? 'Little Fig Kitchen' : 'A table for one?'}</h3><p>{order ? 'House special · warm, just-made' : 'Open a demo workspace to begin.'}</p></div>
                <div className="order-total"><span>ORDER TOTAL</span><strong>{order ? `$${order.total.toFixed(2)}` : '—'}</strong></div>
              </div>
              <div className="order-route">
                <div className="route-visual"><span className="route-start"><ForkKnife size={12} /></span><span className="route-dashes" /><span className="route-end"><MapPin size={12} /></span></div>
                <div className="route-text"><span><strong>Little Fig Kitchen</strong><small>Restaurant · North Beach</small></span><span className="route-distance">1.4 mi</span><span><strong>Home, sweet home</strong><small>Customer drop-off · SF</small></span></div>
              </div>
              <div className="order-progress">
                {STEPS.map((step, index) => {
                  const complete = statusIndex >= index
                  return <div className={`progress-step ${complete ? 'complete' : ''} ${order?.status === step ? 'current' : ''}`} key={step}>
                    <span className="progress-dot">{complete && index < statusIndex ? <Check size={11} /> : <i />}</span>
                    <span className="progress-label">{step.replace('_', ' ')}</span>
                  </div>
                })}
              </div>
              {!workspace && <div className="empty-hint"><span>01</span><p>Start with a demo workspace. We’ll create real test actors through your backend API.</p><button type="button" onClick={() => void createWorkspace()}>Let’s set the table <ArrowRight size={15} /></button></div>}
              {workspace && !order && <div className="empty-hint"><span>02</span><p>Your customer, restaurant and riders are ready. Place a test order to see the dispatch flow.</p><button type="button" onClick={() => void createOrder()} disabled={Boolean(busy)}>Create a little order <ArrowRight size={15} /></button></div>}
              {order?.status === 'PLACED' && <div className="payment-helper">
                <div className="payment-helper-heading"><span className="payment-icon"><ShieldCheck size={15} /></span><div><strong>One small thing before the kitchen starts</strong><small>Payment needs a real signed webhook. We keep the signing secret off this page.</small></div></div>
                <div className="command-copy"><code>{paymentCommand}</code><button type="button" onClick={() => void copyPaymentCommand()} aria-label="Copy payment command">{commandCopied ? <Check size={15} /> : <Copy size={15} />}</button></div>
                <div className="payment-foot">Run this in the project terminal, then refresh the order. <span>AUTHENTICATED WEBHOOK</span></div>
              </div>}
              {order?.status === 'ACCEPTED' && <div className="next-step-banner"><span className="next-step-icon"><Utensils size={16} /></span><span><strong>The kitchen has your order.</strong><small>As the restaurant, let the dispatch desk know when it’s ready.</small></span><button type="button" onClick={() => void markReady()} disabled={Boolean(busy)}>{busy === 'ready' ? 'Sending…' : 'Mark ready'}<ArrowRight size={14} /></button></div>}
            </article>

            <article className="rider-card" id="rider-panel">
              <div className="rider-card-head"><div><div className="eyebrow"><span className="eyebrow-line" />ON THE ROAD</div><h3>Rider desk</h3></div><span className="rider-live"><span /> LIVE</span></div>
              {selectedRider ? <>
                <label className="rider-select-label" htmlFor="rider-select">VIEWING RIDER</label>
                <div className="rider-select-wrap"><div className="rider-avatar"><Bike size={18} /></div><select id="rider-select" value={selectedRider.id} onChange={(event) => { setSelectedRiderId(event.target.value); setOffers([]) }}>{workspace?.riders.map((rider, index) => <option key={rider.id} value={rider.id}>Rider {String(index + 1).padStart(2, '0')} · capacity {rider.capacity}</option>)}</select><ChevronDown size={16} /></div>
                <div className="rider-meta"><span><i className="tiny-dot" /> Online · last ping now</span><span>{selectedRider.capacity} bag slots</span></div>
                <div className="offer-section">
                  <div className="offer-title"><span>INCOMING OFFERS</span><button type="button" onClick={() => void runAction('offers', refreshOffers)} disabled={Boolean(busy)} aria-label="Refresh offers"><RefreshCw size={13} className={busy === 'offers' ? 'spin' : ''} /></button></div>
                  {offers.length > 0 ? offers.map((offer) => <div className="offer-row" key={offer.offer_id}><span className="offer-package"><Package size={15} /></span><span><strong>One lovely delivery</strong><small>Order {offer.order_id.slice(0, 8).toUpperCase()}</small></span><button type="button" onClick={() => void acceptOffer(offer)} disabled={Boolean(busy)}>{busy === 'accept' ? '…' : 'Accept'}</button></div>) : <div className="offer-empty"><span className="offer-empty-icon"><Clock3 size={16} /></span><p>{order?.status === 'READY' && !order.rider_id ? 'Listening for the next offer…' : 'No open offers just yet.'}</p></div>}
                </div>
                <div className="rider-card-foot"><span>RIDER ACTIONS</span><div className="rider-actions">
                  {order?.rider_id === selectedRider.id && (order.status === 'READY' || order.status === 'PICKED_UP') && <button type="button" onClick={() => void progressDelivery()} disabled={Boolean(busy)}>{order.status === 'READY' ? <Package size={13} /> : <Check size={13} />}{order.status === 'READY' ? 'Pick up' : 'Delivered'}</button>}
                  <button type="button" onClick={() => void sendLocationPing()} disabled={!order || Boolean(busy)}><Navigation size={13} /> Send ping</button>
                </div></div>
              </> : <div className="rider-empty"><Bike size={24} /><p>Your riders will show up here.</p><span>Open a demo workspace to get moving.</span></div>}
            </article>
          </section>

          <section className="tracking-section" id="live-track">
            <div className="section-heading tracking-heading">
              <div><div className="eyebrow"><span className="eyebrow-line" />THE LAST MILE</div><h2>A small dot, getting closer<span className="heading-period">.</span></h2></div>
              <div className={`stream-status ${order ? 'stream-on' : ''}`}><Radio size={15} /><span>{order ? 'SSE · LIVE TRACKING' : 'WAITING FOR AN ORDER'}</span></div>
            </div>
            <div className="tracking-card">
              <div className="tracking-map">
                <div className="tracking-map-top"><span className="map-kicker">A LITTLE TOUR OF THE NEIGHBOURHOOD</span><span className="map-round"><Navigation size={13} /> NORTH BEACH, SF</span></div>
                <svg viewBox="0 0 760 265" role="img" aria-label="Live map showing restaurant, rider and delivery destination">
                  <path d="M-30 49 C89 29 163 103 281 75S470 18 789 61" className="large-road" />
                  <path d="M-28 137 C96 114 169 172 286 145S512 88 789 129" className="large-road" />
                  <path d="M-31 218 C91 178 185 237 295 207S529 166 790 205" className="large-road" />
                  <path d="M77-20C105 42 119 83 104 141s-6 100 19 157M224-25c-22 63 18 114 2 171s-19 100 6 144M399-20c-42 58-4 101-26 157s-19 101 10 147M576-25c-33 72 11 103-14 167s-8 91 13 140M718-20c-44 67-5 119-30 179s-5 90 8 119" className="large-road" />
                  <path d="M10 94C147 98 240 108 346 138s195 43 390 7" className="large-route-shadow" />
                  <path d="M10 94C147 98 240 108 346 138s195 43 390 7" className="large-route" />
                  <circle cx="10" cy="94" r="10" className="large-restaurant" />
                  <circle cx="746" cy="145" r="12" className="large-home-ring" />
                  <path d="M746 136a8 8 0 0 0-8 8c0 6 8 14 8 14s8-8 8-14a8 8 0 0 0-8-8Zm0 10.5a2.5 2.5 0 1 1 0-5 2.5 2.5 0 0 1 0 5Z" className="large-home" />
                  <g transform={`translate(${Math.max(80, Math.min(685, 358 + (mapPoint.x - 160) * 1.7))} ${Math.max(52, Math.min(218, 136 + (mapPoint.y - 100) * 1.1))})`}>
                    <circle r="22" className="large-rider-wave" />
                    <circle r="11" className="large-rider" />
                    <path d="M-4 0h8M-3-3l6 6" className="large-rider-mark" />
                  </g>
                  <text x="16" y="76" className="map-place">LITTLE FIG</text>
                  <text x="691" y="175" className="map-place">YOUR DOOR</text>
                  <text x="54" y="185" className="map-neighbourhood">NORTH BEACH</text>
                  <text x="336" y="54" className="map-neighbourhood">TELEGRAPH HILL</text>
                  <text x="502" y="231" className="map-neighbourhood">JACKSON SQUARE</text>
                </svg>
                <div className="map-scale"><span /> 0.5 mi</div>
              </div>
              <div className="tracking-info">
                <div className="tracking-info-top"><span className="tracking-avatar"><Bike size={18} /></span><span><strong>{order?.rider_id ? `Rider ${order.rider_id.slice(0, 4).toUpperCase()}` : 'Your rider, when assigned'}</strong><small>{order?.rider_id ? 'Taking the scenic route (the quick one).' : 'We’ll introduce you when the offer is accepted.'}</small></span><span className={`tracking-online ${order?.rider_id ? 'has-rider' : ''}`} /></div>
                <div className="tracking-divider" />
                <div className="eta-block"><div><span>ESTIMATED ARRIVAL</span><strong>{tracking?.eta_minutes ? `${tracking.eta_minutes} min` : '— —'}</strong></div><span className="eta-soft">{tracking?.eta_minutes ? 'give or take a little' : 'waiting on a rider ping'}</span></div>
                <div className="tracking-message"><span className="message-star">✳</span><span>{activityText}</span></div>
                <div className="tracking-footer"><span><span className={`sse-dot ${order ? 'sse-connected' : ''}`} />{order ? 'Connected to your live order' : 'Your tracking link will appear here'}</span><span>{tracking?.lat != null ? `${tracking.lat.toFixed(4)}, ${tracking.lng?.toFixed(4)}` : '—'}</span></div>
              </div>
            </div>
          </section>

          <footer className="page-footer"><span>GOOD FOOD, FINDING ITS WAY.</span><span>BUILT FOR THE NEIGHBOURHOOD <span className="footer-tomato">✳</span></span></footer>
        </div>
      </main>
    </div>
  )
}

export default App
