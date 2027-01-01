/* ============================================================
   蛋仔 165帧补丁 · 交互演示脚本（讨论用，不进 APK）
   - LSPosed 优先：主卡是"操作自查清单 + 引导按钮"，勾选由用户自己点，
     不假装检测；Shizuku 是折叠的免 root 备选，保留授权、修补、日志全流程。
   - 所有状态都是演示：不真的打开 LSPosed / 蛋仔 / Shizuku / 改文件。
   - 每个按钮、每次界面切换都有可见反馈（按压 / 文案交换 / 面板滑动 / Toast）。
   ============================================================ */
(function () {
  'use strict';

  var app = document.querySelector('.app');
  if (!app) return;

  var layout = app.getAttribute('data-layout') || 'single'; /* single | tabs */
  var EASE = 'cubic-bezier(0.22, 1, 0.36, 1)';
  /* 进度阈值（对应后端进度点）；第三项 40 → 下一步 80 */
  var STEP_BOUNDS = [[12, '停止'], [30, '读取'], [40, '打补丁'], [90, '写回'], [101, '启动']];

  function $(sel, root) { return (root || app).querySelector(sel); }
  function $$(sel, root) { return Array.prototype.slice.call((root || app).querySelectorAll(sel)); }
  function role(name) { return $('[data-role="' + name + '"]'); }
  function reduced() {
    return !!(window.matchMedia && window.matchMedia('(prefers-reduced-motion: reduce)').matches);
  }

  /* ---------- 状态（全部为演示数据） ---------- */
  var simState = 'authorized'; /* 初始：未运行（演示条可切） */
  var phase = 'idle';          /* idle | running | success | failed */
  var failDemo = false;
  var confirmDemo = true;
  var authPending = false;
  var confirmPending = false;
  var tourRunning = false;
  var last = { percent: 0, label: '准备中', step: 0 };

  /* Shizuku 状态机。kind 对应徽标颜色，action 对应修补按钮的动作 */
  var STATES = {
    authorized: {
      kind: 'accent', badge: '已授权', dot: true,
      text: '已连接并授权，可以修补。',
      primary: '立即修补并启动蛋仔', action: 'patch', disabled: false
    },
    noapp: {
      kind: 'neutral', badge: '未检测到 Shizuku', dot: true,
      text: '需要 Shizuku（或 Sui 等内置实现）。装好并启动服务后回到本页，这里会自动刷新。',
      primary: '先安装 Shizuku', action: 'none', disabled: true
    },
    notrunning: {
      kind: 'warn', badge: 'Shizuku 未运行', dot: true,
      text: 'Shizuku 服务没在跑。打开 Shizuku 启动服务（无线调试或 root 模式）后返回本页。',
      primary: '打开 Shizuku 启动服务', action: 'open-shizuku', disabled: false
    },
    unauthorized: {
      kind: 'warn', badge: '已连接 · 未授权', dot: true,
      text: '已连上 Shizuku，还差一步授权。点下方按钮，在弹窗里选择「允许」。',
      primary: '授权 Shizuku', action: 'auth', disabled: false
    },
    incompatible: {
      kind: 'danger', badge: '版本不兼容', dot: true,
      text: '当前 Shizuku 缺少所需的 newProcess 接口，请升级 Shizuku（或 Sui）。',
      primary: '请升级 Shizuku', action: 'none', disabled: true
    },
    detectfail: {
      kind: 'danger', badge: '检测失败', dot: true,
      text: 'Shizuku 检测失败：Binder 调用超时。',
      primary: '无法修补', action: 'none', disabled: true
    }
  };

  var els = {
    app: app,
    scroll: role('scroll'),
    primary: role('primary'),
    primaryLabel: role('primary-label'),
    shizukuPrimary: role('shizuku-primary'),
    shizukuPrimaryLabel: role('shizuku-primary-label'),
    shizukuBadge: role('shizuku-badge'),
    shizukuBadgeText: role('shizuku-badge-text'),
    shizukuBadgeDot: role('shizuku-badge-dot'),
    shizukuFold: role('shizuku-fold'),
    shizukuToggle: role('shizuku-toggle'),
    checkItems: $$('.check-item'),
    checkProgress: role('check-progress'),
    statusText: role('status-text'),
    permToggle: role('perm-toggle'),
    permText: role('perm-text'),
    progressArea: role('progress-area'),
    fill: role('fill'),
    num: role('num'),
    labelText: role('label-text'),
    track: role('track'),
    steps: $$('[data-role="step"]'),
    result: role('result'),
    resultIcon: role('result-icon'),
    resultTitle: role('result-title'),
    resultBody: role('result-body'),
    resultNote: role('result-note'),
    logCard: role('log-card'),
    logWrap: role('log-wrap'),
    log: role('log'),
    logToggle: role('log-toggle'),
    toast: role('toast'),
    modal: role('modal'),
    tabbar: role('tabbar'),
    tabInk: role('tab-ink'),
    tabs: $$('.tab'),
    panels: $$('.panel')
  };

  /* ============================================================
     基础工具：定时器 / 文案交换 / 按钮脉冲 / Toast
     ============================================================ */
  var timers = [];
  function later(fn, ms) {
    var id = setTimeout(function () { fn(); }, ms);
    timers.push(id);
    return id;
  }
  function clearTimers() {
    timers.forEach(function (id) { clearTimeout(id); });
    timers = [];
  }

  /* 文案切换：淡出滑走 → 换字 → 淡入；即时切换（进度数字）不跑动画 */
  function swapText(el, text, instant) {
    if (!el) return;
    if (el.textContent === text) return;
    if (el._swapTimer) { clearTimeout(el._swapTimer); el._swapTimer = null; }
    if (instant || reduced()) { el.textContent = text; return; }
    el.classList.add('swapping');
    var h = function () {
      el.textContent = text;
      el.classList.remove('swapping');
      void el.offsetWidth;
      el.classList.add('swap-in');
      el._swapTimer = setTimeout(function () {
        el.classList.remove('swap-in');
        el._swapTimer = null;
      }, 210);
    };
    el._swapTimer = setTimeout(h, 90);
  }

  function setButton(el, labelEl, label, disabled, instant) {
    if (!el) return;
    swapText(labelEl, label, instant);
    el.classList.toggle('is-disabled', !!disabled);
    el.setAttribute('aria-disabled', disabled ? 'true' : 'false');
  }

  function pulse(el) {
    if (!el || reduced()) return;
    el.classList.remove('press-flash');
    void el.offsetWidth;
    el.classList.add('press-flash');
  }

  var toastTimer = null;
  function toast(msg) {
    if (!els.toast) return;
    els.toast.textContent = msg;
    els.toast.classList.remove('show');
    void els.toast.offsetWidth;
    els.toast.classList.add('show');
    clearTimeout(toastTimer);
    toastTimer = setTimeout(function () { els.toast.classList.remove('show'); }, 2800);
  }

  /* ============================================================
     LSPosed（主线）：操作自查清单 + 引导按钮
     注意：勾选只是"你自己做过"的标记，App 不做任何检测
     ============================================================ */
  function isChecked(i) {
    var it = els.checkItems[i];
    return !!it && it.getAttribute('aria-pressed') === 'true';
  }

  function guideAction() {
    if (!isChecked(0) || !isChecked(1)) {
      return {
        action: 'open-lsposed',
        label: isChecked(0) ? '打开 LSPosed 勾选作用域' : '打开 LSPosed 管理器'
      };
    }
    return { action: 'open-game', label: '打开蛋仔' };
  }

  function applyLspState() {
    var g = guideAction();
    setButton(els.primary, els.primaryLabel, g.label, false, false);
    if (els.checkProgress) {
      var n = els.checkItems.filter(function (it) { return it.getAttribute('aria-pressed') === 'true'; }).length;
      els.checkProgress.textContent = n + ' / ' + els.checkItems.length;
    }
  }

  function onPrimary() {
    var g = guideAction();
    pulse(els.primary);
    if (g.action === 'open-lsposed') {
      toast('已打开 LSPosed 管理器（演示）');
    } else if (isChecked(2)) {
      toast('已打开蛋仔派对（演示）');
    } else {
      toast('已打开蛋仔派对（演示）；进游戏确认「165帧」后回来勾第 3 步');
    }
  }

  /* 勾选一项：画勾（SVG path 描边动画）+ 方框弹一下 + 整行闪一下 + 文案变色 */
  function toggleCheck(item, force) {
    var on = item.getAttribute('aria-pressed') === 'true';
    var next = (typeof force === 'boolean') ? force : !on;
    if (next === on) return;
    item.setAttribute('aria-pressed', next ? 'true' : 'false');
    if (next && !reduced()) {
      var box = $('.check-box', item);
      var path = box ? $('path', box) : null;
      if (box) {
        box.animate([
          { transform: 'scale(1)' },
          { transform: 'scale(1.18)' },
          { transform: 'scale(1)' }
        ], { duration: 260, easing: EASE });
      }
      if (path) {
        path.animate([
          { strokeDasharray: '24', strokeDashoffset: '24' },
          { strokeDasharray: '24', strokeDashoffset: '0' }
        ], { duration: 300, easing: EASE, fill: 'forwards' });
      }
      var li = item.parentElement;
      if (li) {
        var soft = getComputedStyle(document.body).getPropertyValue('--accent-soft').trim() || 'rgba(43,179,162,.18)';
        li.animate([
          { backgroundColor: soft },
          { backgroundColor: 'rgba(0,0,0,0)' }
        ], { duration: 520, easing: EASE });
      }
    }
    applyLspState();
  }

  /* ============================================================
     Shizuku（备选）：状态 / 进度 / 结果 / 日志
     ============================================================ */
  function setShizukuBadge(kind, text, live, instant) {
    if (!els.shizukuBadge) return;
    els.shizukuBadge.dataset.kind = kind;
    var dot = els.shizukuBadgeDot;
    if (dot) {
      dot.classList.toggle('live', !!live);
      dot.hidden = false;
    }
    swapText(els.shizukuBadgeText, text, !!live || !!instant);
  }

  function stepIndexFor(percent) {
    for (var i = 0; i < STEP_BOUNDS.length; i++) {
      if (percent <= STEP_BOUNDS[i][0]) return i;
    }
    return STEP_BOUNDS.length - 1;
  }

  function fillIndeterminate() {
    if (!els.fill) return;
    els.fill.classList.remove('indeterminate');
    if (reduced()) return;
    void els.fill.offsetWidth;
    els.fill.classList.add('indeterminate');
  }

  function restartIndeterminate() {
    if (!els.fill) return;
    els.fill.classList.remove('indeterminate');
    if (reduced() || phase !== 'running') return;
    void els.fill.offsetWidth;
    els.fill.classList.add('indeterminate');
  }

  function setSteps(activeStep, mode) {
    els.steps.forEach(function (s, i) {
      var sstate = (mode === 'fail')
        ? (i < activeStep ? 'done' : i === activeStep ? 'fail' : 'todo')
        : (mode === 'done' ? 'done' : (i < activeStep ? 'done' : i === activeStep ? 'active' : 'todo'));
      s.dataset.s = sstate;
    });
  }

  function updateProgress(p) {
    last.percent = p.percent;
    last.label = p.label;
    last.step = stepIndexFor(p.percent);
    if (els.num) els.num.textContent = p.percent + '%';
    var pct = Math.max(0, Math.min(100, p.percent));
    if (els.fill) els.fill.style.transform = 'scaleX(' + (pct / 100) + ')';
    if (els.track) els.track.setAttribute('aria-valuenow', String(p.percent));
    if (els.labelText) els.labelText.textContent = p.label;
    setSteps(last.step, 'run');
  }

  function applyShizukuState() {
    var running = phase === 'running';
    els.app.dataset.running = running ? 'true' : 'false';

    if (running) {
      if (els.shizukuBadge) els.shizukuBadge.dataset.kind = 'info';
      setShizukuBadge('info', '修补中 ' + last.percent + '%', true, true);
      setButton(els.shizukuPrimary, els.shizukuPrimaryLabel, '修补中… ' + last.percent + '%', true, true);
      els.progressArea.hidden = false;
      els.progressArea.dataset.phase = 'running';
      els.result.hidden = true;
      setSteps(last.step, 'run');
      return;
    }

    if (phase === 'success' || phase === 'failed') {
      var ok = phase === 'success';
      setShizukuBadge(ok ? 'success' : 'danger', ok ? '补丁完成' : '修补失败', false, false);
      setButton(els.shizukuPrimary, els.shizukuPrimaryLabel, ok ? '重新修补并启动蛋仔' : '重试', false, false);
      els.progressArea.hidden = false;
      els.progressArea.dataset.phase = phase;
      els.result.hidden = false;
      els.result.dataset.kind = phase;
      setSteps(last.step, ok ? 'done' : 'fail');
      return;
    }

    var s = STATES[simState] || STATES.noapp;
    setShizukuBadge(s.kind, s.badge, false, false);
    swapText(els.statusText, s.text);
    setButton(els.shizukuPrimary, els.shizukuPrimaryLabel, s.primary, !!s.disabled, false);
    els.progressArea.hidden = true;
    els.progressArea.dataset.phase = 'idle';
    els.result.hidden = true;
  }

  function applyState() {
    applyLspState();
    applyShizukuState();
  }

  /* ---------- 折叠：Shizuku 备选卡（仅 single 布局） ---------- */
  function setFold(open) {
    if (!els.shizukuFold) return;
    els.shizukuFold.dataset.open = open ? 'true' : 'false';
    if (els.shizukuToggle) els.shizukuToggle.setAttribute('aria-expanded', open ? 'true' : 'false');
  }
  function isFoldOpen() {
    return !els.shizukuFold || els.shizukuFold.dataset.open === 'true';
  }

  /* ---------- 日志 ---------- */
  var logLines = [];
  function renderLog() {
    if (!els.log) return;
    els.log.textContent = logLines.join('\n');
    if (els.log) els.log.scrollTop = els.log.scrollHeight;
  }
  function setLogs(lines) { logLines = lines.slice(); renderLog(); }
  function appendLog(line) {
    var d = new Date();
    function pad(n) { return (n < 10 ? '0' : '') + n; }
    logLines.push(pad(d.getHours()) + ':' + pad(d.getMinutes()) + ':' + pad(d.getSeconds()) + ' ' + line);
    if (logLines.length > 60) logLines = logLines.slice(-60);
    renderLog();
  }
  function setLogOpen(open) {
    if (!els.logCard) return;
    els.logCard.dataset.open = open ? 'true' : 'false';
    if (els.logToggle) {
      els.logToggle.textContent = open ? '收起' : '展开';
      els.logToggle.setAttribute('aria-expanded', open ? 'true' : 'false');
    }
  }

  /* ---------- 确认框 ---------- */
  function openModal() {
    if (!els.modal) return;
    els.modal.hidden = false;
    els.modal.classList.remove('closing');
    void els.modal.offsetWidth;
    els.modal.classList.add('open');
  }
  function closeModal() {
    if (!els.modal) return;
    els.modal.classList.remove('open');
    els.modal.classList.add('closing');
    if (els.modal._closeTimer) clearTimeout(els.modal._closeTimer);
    els.modal._closeTimer = setTimeout(function () {
      els.modal.hidden = true;
      els.modal.classList.remove('closing');
      els.modal._closeTimer = null;
    }, 360);
  }

  function cancelRun() {
    clearTimers();
    tourRunning = false;
    authPending = false;
    confirmPending = false;
    if (els.fill) els.fill.classList.remove('indeterminate');
    els.app.dataset.running = 'false';
  }

  /* ---------- 修补流程（演示：按真实 PatchFlow 的 9 个进度点走） ---------- */
  var DEMO_POINTS = [
    { percent: 5, label: '停止蛋仔', log: '停止蛋仔: (exit=0)' },
    { percent: 12, label: '检查当前热更脚本', log: '检查当前热更脚本: 48,058,712 B' },
    { percent: 20, label: '备份原版脚本', log: '备份原版脚本: .eggy_frame_unlock_orig' },
    { percent: 30, label: '读取脚本到本 App', log: '读取脚本到本 App: ok' },
    { percent: 40, label: '解析 NPK 并打入 165 帧补丁（约 2 秒）', log: '解析 NPK 并打入 165 帧补丁: 4 处命中' },
    { percent: 80, label: '原子写回游戏脚本', log: '原子写回游戏脚本: ok' },
    { percent: 90, label: '校验写回结果', log: '校验写回结果: sha256 一致' },
    { percent: 95, label: '启动蛋仔', log: '启动蛋仔: monkey 已发出请求' },
    { percent: 100, label: '完成', log: '完成: ok=true' }
  ];
  var FAIL_AT_PERCENT = 90;

  function startPatch() {
    tourRunning = false;
    clearTimers();
    if (phase === 'running') return;
    confirmPending = false;
    if (els.fill) els.fill.classList.remove('indeterminate');
    if (els.logWrap) els.logWrap.scrollTop = 0;
    els.progressArea.hidden = false;
    els.result.hidden = true;
    if (layout === 'single') {
      setFold(true);
      if (els.shizukuFold) {
        els.shizukuFold.scrollIntoView({ block: 'start', behavior: reduced() ? 'auto' : 'smooth' });
      }
    }
    phase = 'running';
    last = { percent: 0, label: '准备中', step: 0 };
    els.fill.style.transitionDuration = '0ms';
    els.fill.style.transform = 'scaleX(0)';
    els.num.textContent = '0%';
    els.track.setAttribute('aria-valuenow', '0');
    els.labelText.textContent = '准备中';
    setSteps(0, 'run');
    setLogs(['========== 开始修补… ==========']);
    setLogOpen(true);
    applyShizukuState();

    var i = 0;
    var gap = 300;
    function schedule(j, ms) {
      later(function () { runPoint(j); }, ms);
    }
    function runPoint(j) {
      if (phase !== 'running') return;
      var pt = DEMO_POINTS[j];
      if (failDemo && pt.percent >= FAIL_AT_PERCENT) {
        appendLog('校验写回结果: sha256 不一致（演示：失败演示已开启）');
        finishPatch(false, '修补失败，详见日志');
        return;
      }
      els.fill.style.transitionDuration = pt.percent === 40 ? '400ms' : (pt.percent === 80 ? '520ms' : '240ms');
      updateProgress(pt);
      appendLog(pt.log);
      applyShizukuState();
      if (pt.percent === 40) restartIndeterminate();
      if (pt.percent === 80) els.fill.classList.remove('indeterminate');
      if (j === DEMO_POINTS.length - 1) {
        finishPatch(true, '补丁完成');
        return;
      }
      var delay = pt.percent === 40 ? 1500 : (pt.percent === 80 ? 700 : gap);
      schedule(j + 1, delay);
    }
    schedule(i, 260);
  }

  function finishPatch(ok, summary) {
    phase = ok ? 'success' : 'failed';
    last.step = Math.max(0, Math.min(last.step, DEMO_POINTS.length - 1));
    if (ok) last.step = 4;
    if (els.fill) els.fill.classList.remove('indeterminate');
    els.result.dataset.kind = phase;

    var icon = els.resultIcon, title = els.resultTitle, body = els.resultBody, note = els.resultNote;
    if (icon) icon.textContent = ok ? '✓' : '✕';
    if (title) title.textContent = ok ? '补丁完成' : '修补失败';
    if (body) {
      body.textContent = ok
        ? '进游戏后：设置 → 界面 → 帧率 → 选择「165帧」。已请求启动蛋仔。'
        : (summary || '修补失败，详见日志');
    }
    if (note) {
      note.textContent = ok
        ? '大版本更新或热更会替换 script.npk，补丁会失效，届时回来再修补一次。'
        : '原版备份 .eggy_frame_unlock_orig 仍在游戏 Documents 目录，可用于手动还原。';
    }

    restartResult();
    applyShizukuState();
    if (!ok) setLogOpen(true);

    last.percent = ok ? 100 : last.percent;
    els.num.textContent = last.percent + '%';

    if (els.result) els.result.scrollIntoView({ block: 'nearest', behavior: reduced() ? 'auto' : 'smooth' });
  }

  function restartResult() {
    if (!els.result) return;
    els.result.classList.remove('pop');
    if (reduced()) return;
    void els.result.offsetWidth;
    els.result.classList.add('pop');
  }

  /* ---------- 修补入口（可能先弹确认框） ---------- */
  function requestPatch(fromTour) {
    if (phase === 'running' || authPending || confirmPending) return;
    if (confirmDemo) {
      openModal();
      if (fromTour) {
        later(function () {
          if (!tourRunning || !els.modal || !els.modal.classList.contains('open')) return;
          closeModal();
          later(function () {
            if (!tourRunning) return;
            tourRunning = false;
            startPatch();
          }, 160);
        }, 1400);
      }
      return;
    }
    tourRunning = false;
    startPatch();
  }

  function doAuth() {
    authPending = true;
    setButton(els.shizukuPrimary, els.shizukuPrimaryLabel, '等待授权弹窗…', true, true);
    toast('已发出授权请求（演示）；请在弹窗中选择「允许」');
    later(function () {
      authPending = false;
      simState = 'authorized';
      phase = 'idle';
      appendLog('Shizuku 授权: 已允许（演示）');
      applyState();
      syncDemoBar();
      toast('Shizuku 已授权（演示）');
    }, 900);
  }

  function onShizukuPrimary() {
    if (phase === 'running' || authPending || confirmPending) return;
    if (phase === 'success' || phase === 'failed') {
      if (simState !== 'authorized') return;
      pulse(els.shizukuPrimary);
      requestPatch(false);
      return;
    }
    var s = STATES[simState];
    if (!s || s.action === 'none') return;
    pulse(els.shizukuPrimary);
    if (s.action === 'open-shizuku') {
      toast('已打开 Shizuku（演示）；启动服务后回到这里');
    } else if (s.action === 'auth') {
      doAuth();
    } else if (s.action === 'patch') {
      requestPatch(false);
    }
  }

  /* ============================================================
     重置 / 演示条
     ============================================================ */
  function resetAll(silent) {
    cancelRun();
    closeModal();
    if (els.logWrap) els.logWrap.scrollTop = 0;
    simState = 'authorized';
    phase = 'idle';
    failDemo = false;
    last = { percent: 0, label: '准备中', step: 0 };
    els.checkItems.forEach(function (it) { it.setAttribute('aria-pressed', 'false'); });
    if (els.checkProgress) els.checkProgress.textContent = '0 / ' + els.checkItems.length;
    els.permText.hidden = true;
    els.permToggle.textContent = '查看权限说明';
    els.permToggle.setAttribute('aria-expanded', 'false');
    els.result.hidden = true;
    els.fill.classList.remove('indeterminate');
    els.fill.style.transitionDuration = '0ms';
    els.fill.style.transform = 'scaleX(0)';
    els.num.textContent = '0%';
    els.labelText.textContent = '准备中';
    setLogs(['就绪。']);
    setLogOpen(false);
    setFold(false);
    if (layout === 'tabs') setTab('lsposed');
    if (els.scroll) els.scroll.scrollTo({ top: 0, behavior: (silent || reduced()) ? 'auto' : 'smooth' });
    applyState();
    syncDemoBar();
    if (!silent) toast('已重置（演示）');
  }

  function syncDemoBar() {
    $$('[data-demo-state]', document).forEach(function (b) {
      b.setAttribute('aria-pressed', b.dataset.demoState === simState ? 'true' : 'false');
    });
    var f = $('[data-demo="fail"]', document);
    if (f) {
      f.setAttribute('aria-pressed', failDemo ? 'true' : 'false');
      f.textContent = failDemo ? '失败演示：开' : '失败演示';
    }
    var c = $('[data-demo="confirm"]', document);
    if (c) {
      c.setAttribute('aria-pressed', confirmDemo ? 'true' : 'false');
      c.textContent = confirmDemo ? '确认框：开' : '确认框：关';
    }
  }

  /* ---------- Tabs（仅 tabs 布局） ---------- */
  function moveInk() {
    if (!els.tabbar || !els.tabInk) return;
    var active = els.tabs.filter(function (t) { return t.getAttribute('aria-selected') === 'true'; })[0];
    if (!active) return;
    var ink = els.tabInk;
    var tb = els.tabbar.getBoundingClientRect();
    var r = active.getBoundingClientRect();
    ink.style.left = '0';
    ink.style.width = r.width + 'px';
    ink.style.transform = 'translateX(' + (r.left - tb.left - els.tabbar.clientLeft) + 'px)';
  }
  function setTab(name) {
    if (layout !== 'tabs') return;
    els.tabbar.dataset.active = name;
    els.tabs.forEach(function (t) { t.setAttribute('aria-selected', t.dataset.tab === name ? 'true' : 'false'); });
    els.panels.forEach(function (p) {
      var on = p.dataset.panel === name;
      p.classList.toggle('active', on);
      p.setAttribute('aria-hidden', on ? 'false' : 'true');
    });
    moveInk();
    if (els.scroll) els.scroll.scrollTo({ top: 0, behavior: reduced() ? 'auto' : 'smooth' });
  }

  /* ---------- 自动演示：清单 → 打开蛋仔 → 展开 Shizuku → 授权态 → 修补 ---------- */
  function startTour() {
    resetAll(true);
    tourRunning = true;
    toast('自动演示：开始（约 8 秒）');
    if (layout === 'tabs') setTab('lsposed');
    later(function () { if (tourRunning) toggleCheck(els.checkItems[0], true); }, 550);
    later(function () { if (tourRunning) toggleCheck(els.checkItems[1], true); }, 1250);
    later(function () { if (tourRunning) toggleCheck(els.checkItems[2], true); }, 1950);
    later(function () {
      if (!tourRunning) return;
      toast('按钮已变成「打开蛋仔」——点一下就会打开（演示）');
      if (els.primary) {
        els.primary.classList.add('tour-hint');
        setTimeout(function () { if (els.primary) els.primary.classList.remove('tour-hint'); }, 900);
      }
    }, 2500);
    later(function () {
      if (!tourRunning) return;
      simState = 'authorized';
      phase = 'idle';
      if (layout === 'tabs') { setTab('shizuku'); }
      else { setFold(true); }
      applyState();
      syncDemoBar();
      toast('切到兜底的 Shizuku 模式，演示一次修补');
    }, 3650);
    later(function () {
      if (tourRunning) requestPatch(true);
    }, 4600);
  }

  /* ============================================================
     事件接线
     ============================================================ */
  if (els.primary) els.primary.addEventListener('click', onPrimary);
  if (els.shizukuPrimary) els.shizukuPrimary.addEventListener('click', onShizukuPrimary);
  els.checkItems.forEach(function (item) {
    item.addEventListener('click', function () { toggleCheck(item); });
  });

  if (els.shizukuToggle) {
    els.shizukuToggle.addEventListener('click', function () {
      setFold(els.shizukuFold.dataset.open !== 'true');
      applyLspState();
    });
  }

  els.permToggle.addEventListener('click', function () {
    var open = els.permText.hidden;
    els.permText.hidden = !open;
    els.permToggle.textContent = open ? '收起权限说明' : '查看权限说明';
    els.permToggle.setAttribute('aria-expanded', open ? 'true' : 'false');
  });

  els.logToggle.addEventListener('click', function () {
    var open = els.logCard.dataset.open !== 'true';
    if (!open) els.logCard.classList.remove('user-opened');
    setLogOpen(open);
  });

  /* 确认框 */
  if (els.modal) {
    $('.btn-primary', els.modal).addEventListener('click', function () {
      if (!els.modal.classList.contains('open') || confirmPending) return;
      closeModal();
      confirmPending = true;
      later(function () {
        confirmPending = false;
        startPatch();
      }, 130);
    });
    $('.modal-cancel', els.modal).addEventListener('click', function () {
      cancelModal();
    });
    $('.modal-backdrop', els.modal).addEventListener('click', function () {
      cancelModal();
    });
  }
  function cancelModal() {
    if (!els.modal || !els.modal.classList.contains('open')) return;
    closeModal();
    if (tourRunning) { tourRunning = false; clearTimers(); }
  }

  /* Tabs */
  els.tabs.forEach(function (t) {
    t.addEventListener('click', function () { setTab(t.dataset.tab); });
  });

  /* 演示条：Shizuku 状态 */
  $$('[data-demo-state]', document).forEach(function (b) {
    b.addEventListener('click', function () {
      var label = b.textContent;
      cancelRun();
      closeModal();
      simState = b.dataset.demoState;
      phase = 'idle';
      els.result.hidden = true;
      els.fill.classList.remove('indeterminate');
      if (layout === 'tabs') setTab('shizuku');
      else setFold(true);
      applyState();
      syncDemoBar();
      toast('Shizuku 演示状态：' + label);
      if (layout === 'single' && els.shizukuFold) {
        setTimeout(function () {
          els.shizukuFold.scrollIntoView({ block: 'start', behavior: reduced() ? 'auto' : 'smooth' });
        }, 60);
      }
    });
  });

  var failBtn = $('[data-demo="fail"]', document);
  if (failBtn) failBtn.addEventListener('click', function () {
    failDemo = !failDemo;
    syncDemoBar();
    toast(failDemo ? '失败演示已开启：下次修补会在校验步骤失败' : '失败演示已关闭');
  });

  var confirmBtn = $('[data-demo="confirm"]', document);
  if (confirmBtn) confirmBtn.addEventListener('click', function () {
    confirmDemo = !confirmDemo;
    syncDemoBar();
    toast(confirmDemo ? '修补确认框已开启：点修补先弹确认' : '修补确认框已关闭：点修补立即执行');
  });

  var resetBtn = $('[data-demo="reset"]', document);
  if (resetBtn) resetBtn.addEventListener('click', function () { resetAll(false); });

  var tourBtn = $('[data-demo="tour"]', document);
  if (tourBtn) tourBtn.addEventListener('click', function () {
    cancelRun();
    closeModal();
    startTour();
  });

  /* 键盘：Esc 关弹窗 / 停止自动演示 */
  document.addEventListener('keydown', function (e) {
    if (e.key !== 'Escape') return;
    if (els.modal && els.modal.classList.contains('open')) { cancelModal(); return; }
    if (tourRunning) { tourRunning = false; clearTimers(); toast('自动演示已停止'); }
  });

  /* ---------- 初始化 ---------- */
  if (els.log) setLogs(['就绪。']);
  setLogOpen(false);
  applyState();
  syncDemoBar();
  if (layout === 'tabs') {
    setTab('lsposed');
    window.addEventListener('resize', moveInk);
  }
  requestAnimationFrame(function () { moveInk(); });
})();
