const state = {
    page: 0,
    size: 15,
    totalPages: 0,
    demoSeed: 42
};

function esc(value) {
    if (value === null || value === undefined) return '';
    return String(value)
        .replace(/&/g, '&amp;')
        .replace(/</g, '&lt;')
        .replace(/>/g, '&gt;')
        .replace(/"/g, '&quot;')
        .replace(/'/g, '&#39;');
}

function formatPct(val) {
    return `${(Number(val || 0) * 100).toFixed(1)}%`;
}

function formatTime(iso) {
    if (!iso) return '—';
    return iso.replace('T', ' ').slice(0, 19);
}

const API_KEY_STORAGE = 'voiceAuditApiKey';
let authCancelled = false;

function storedApiKey() {
    return sessionStorage.getItem(API_KEY_STORAGE) || '';
}

async function fetchJson(url, options = {}) {
    const usedKey = storedApiKey();
    const res = await fetch(url, {
        ...options,
        headers: { ...(options.headers || {}), 'X-API-Key': usedKey }
    });
    if (res.status === 401) {
        // Several requests run in parallel: if another one already got a new key, just retry.
        if (storedApiKey() !== usedKey) return fetchJson(url, options);
        if (authCancelled) throw new Error('API key required');
        const key = window.prompt('Enter the audit API key (AUDIT_API_KEY):');
        if (!key) {
            authCancelled = true;
            throw new Error('API key required');
        }
        sessionStorage.setItem(API_KEY_STORAGE, key.trim());
        return fetchJson(url, options);
    }
    if (!res.ok) throw new Error(`HTTP ${res.status}`);
    return res.json();
}

async function loadSummary() {
    const data = await fetchJson('/api/stats/summary');
    document.getElementById('statTotal').textContent = (data.totalCalls ?? 0).toLocaleString();
    document.getElementById('statClean').textContent = (data.cleanCount ?? 0).toLocaleString();
    document.getElementById('statViolations').textContent = (data.violationCount ?? 0).toLocaleString();
    document.getElementById('statReview').textContent = (data.needsReviewCount ?? 0).toLocaleString();
    document.getElementById('statRate').textContent = formatPct(data.violationRate);
}

async function loadRules() {
    const rows = await fetchJson('/api/stats/rules');
    const container = document.getElementById('rulesChart');
    if (!rows.length) {
        container.innerHTML = '<p class="empty-state">No violations recorded yet.</p>';
        return;
    }
    const max = Math.max(...rows.map(r => r.count), 1);
    container.innerHTML = rows.map(r => `
        <div class="bar-row">
            <div class="bar-meta">
                <span>${esc(r.ruleId)}</span>
                <span>${r.count.toLocaleString()}</span>
            </div>
            <div class="bar-track">
                <div class="bar-fill" style="width: ${(r.count / max) * 100}%"></div>
            </div>
        </div>
    `).join('');
}

async function loadSeverity() {
    const rows = await fetchJson('/api/stats/severity');
    const container = document.getElementById('severityChart');
    if (!rows.length) {
        container.innerHTML = '<p class="empty-state">No severity data yet.</p>';
        return;
    }
    const max = Math.max(...rows.map(r => r.count), 1);
    container.innerHTML = rows.map(r => `
        <div class="bar-row">
            <div class="bar-meta">
                <span class="badge badge-${esc(r.severity)}">${esc(r.severity)}</span>
                <span>${r.count.toLocaleString()}</span>
            </div>
            <div class="bar-track">
                <div class="bar-fill sev-${esc(r.severity)}" style="width: ${(r.count / max) * 100}%"></div>
            </div>
        </div>
    `).join('');
}

async function loadBenchmark() {
    const data = await fetchJson('/api/metrics/latest');
    const container = document.getElementById('benchmarkCard');
    if (!data || !data.available) {
        container.innerHTML = '<p class="empty-state">No benchmark run recorded yet.</p>';
        return;
    }
    container.innerHTML = `
        <div class="bench-item">
            <span class="bench-label">Throughput</span>
            <span class="bench-val">${Number(data.throughputCallsPerSec).toLocaleString()} calls/s</span>
        </div>
        <div class="bench-item">
            <span class="bench-label">p95 Latency</span>
            <span class="bench-val">${data.p95LatencyMs} ms</span>
        </div>
        <div class="bench-item">
            <span class="bench-label">Precision</span>
            <span class="bench-val">${formatPct(data.overall?.precision)}</span>
        </div>
        <div class="bench-item">
            <span class="bench-label">Recall</span>
            <span class="bench-val">${formatPct(data.overall?.recall)}</span>
        </div>
    `;
}

async function loadCalls() {
    const verdict = document.getElementById('filterVerdict').value;
    const ruleId = document.getElementById('filterRule').value;
    const severity = document.getElementById('filterSeverity').value;

    const params = new URLSearchParams({ page: state.page, size: state.size });
    if (verdict) params.set('verdict', verdict);
    if (ruleId) params.set('ruleId', ruleId);
    if (severity) params.set('severity', severity);

    const data = await fetchJson(`/api/calls?${params.toString()}`);
    state.totalPages = data.totalPages || 0;

    const tbody = document.getElementById('callsTableBody');
    if (!data.items || !data.items.length) {
        tbody.innerHTML = '<tr><td colspan="5" class="empty-state">No matching calls found.</td></tr>';
    } else {
        tbody.innerHTML = data.items.map(item => {
            const ruleBadges = (item.rules || [])
                .map(r => `<span class="badge badge-rule">${esc(r)}</span>`)
                .join('') || '<span class="subtitle">—</span>';
            const sevBadge = item.maxSeverity
                ? `<span class="badge badge-${esc(item.maxSeverity)}">${esc(item.maxSeverity)}</span>`
                : '—';
            return `
                <tr data-call-id="${esc(item.callId)}">
                    <td class="mono">${esc(item.callId.slice(0, 18))}…</td>
                    <td>${esc(formatTime(item.startedAt))}</td>
                    <td>${ruleBadges}</td>
                    <td>${sevBadge}</td>
                    <td><span class="badge badge-${esc(item.verdict)}">${esc(item.verdict)}</span></td>
                </tr>
            `;
        }).join('');
        tbody.querySelectorAll('tr[data-call-id]').forEach(row => {
            row.addEventListener('click', () => openCallModal(row.dataset.callId));
        });
    }

    document.getElementById('pageInfo').textContent =
        `Page ${data.totalPages === 0 ? 0 : state.page + 1} of ${data.totalPages} (${data.totalElements} calls)`;
    document.getElementById('prevPage').disabled = state.page <= 0;
    document.getElementById('nextPage').disabled = state.page + 1 >= state.totalPages;
}

async function openCallModal(callId) {
    const detail = await fetchJson(`/api/calls/${encodeURIComponent(callId)}`);
    document.getElementById('modalTitle').textContent = `Call ${detail.callId}`;
    document.getElementById('modalMeta').textContent =
        `Customer: ${detail.customerId} · TZ: ${detail.timezone} · Verdict: ${detail.verdict}`
        + (detail.semanticScore !== null && detail.semanticScore !== undefined
            ? ` · Semantic risk: ${detail.semanticScore.toFixed(2)}`
            : '');

    const flaggedIndices = new Set((detail.violations || []).map(v => v.utteranceIndex));
    const violationsEl = document.getElementById('modalViolations');
    if (!detail.violations || !detail.violations.length) {
        violationsEl.innerHTML = '<p class="empty-state">No rule violations recorded.</p>';
    } else {
        violationsEl.innerHTML = detail.violations.map(v => `
            <div class="violation-item">
                <div>
                    <span class="badge badge-rule">${esc(v.ruleId)}</span>
                    <span class="badge badge-${esc(v.severity)}">${esc(v.severity)}</span>
                    <span class="subtitle">Utterance #${v.utteranceIndex}</span>
                </div>
                <p style="margin:6px 0 2px;"><strong>Evidence:</strong> <span class="mono">${esc(v.evidence)}</span></p>
                <p style="margin:0;">${esc(v.explanation)}</p>
            </div>
        `).join('');
    }

    const transcriptEl = document.getElementById('modalTranscript');
    transcriptEl.innerHTML = (detail.utterances || []).map(u => {
        const flagged = flaggedIndices.has(u.index);
        return `
            <div class="utterance-item ${flagged ? 'utterance-flagged' : ''}">
                <div class="utterance-head">
                    <span>#${u.index} · ${esc(u.speaker)}</span>
                    <span>+${u.offsetSeconds}s</span>
                </div>
                <div>${esc(u.text)}</div>
            </div>
        `;
    }).join('') || '<p class="empty-state">Empty transcript.</p>';

    document.getElementById('detailOverlay').classList.remove('hidden');
}

async function refreshAll() {
    try {
        await Promise.all([loadSummary(), loadRules(), loadSeverity(), loadBenchmark(), loadCalls()]);
    } catch (err) {
        console.error('Refresh error:', err);
    }
}

document.getElementById('generateBtn').addEventListener('click', async () => {
    const btn = document.getElementById('generateBtn');
    btn.disabled = true;
    btn.textContent = 'Generating…';
    try {
        await fetchJson(`/api/demo/generate?count=1000&seed=${state.demoSeed++}`, { method: 'POST' });
        setTimeout(refreshAll, 500);
    } finally {
        btn.disabled = false;
        btn.textContent = 'Generate demo calls';
    }
});

['filterVerdict', 'filterRule', 'filterSeverity'].forEach(id => {
    document.getElementById(id).addEventListener('change', () => {
        state.page = 0;
        loadCalls();
    });
});

document.getElementById('prevPage').addEventListener('click', () => {
    if (state.page > 0) {
        state.page--;
        loadCalls();
    }
});

document.getElementById('nextPage').addEventListener('click', () => {
    if (state.page + 1 < state.totalPages) {
        state.page++;
        loadCalls();
    }
});

document.getElementById('closeModal').addEventListener('click', () => {
    document.getElementById('detailOverlay').classList.add('hidden');
});

document.getElementById('detailOverlay').addEventListener('click', (e) => {
    if (e.target.id === 'detailOverlay') {
        document.getElementById('detailOverlay').classList.add('hidden');
    }
});

refreshAll();
setInterval(refreshAll, 5000);
