<script setup>
defineProps({
  title: { type: String, required: true },
  description: { type: String, required: true },
})
</script>

<template>
  <div class="access-layout">
    <aside class="access-intro" aria-label="HDR Console">
      <RouterLink class="access-brand" to="/">
        <span class="access-mark" aria-hidden="true">H</span>
        <span>HDR Console</span>
      </RouterLink>

      <div class="access-copy">
        <p class="access-heading">手写数字<br />识别控制台</p>
        <p>在线训练模型、识别手写数字，查看每次识别的结果。</p>
      </div>

      <div class="access-art" aria-hidden="true">
        <div class="access-pad"><span>7</span></div>
        <span class="access-arrow">→</span>
        <div class="access-output"><span>识别示例</span><b>7</b></div>
      </div>
    </aside>

    <main class="access-main">
      <div class="access-card">
        <h1>{{ title }}</h1>
        <p class="access-description">{{ description }}</p>
        <slot />
        <nav class="access-links" aria-label="账号入口"><slot name="links" /></nav>
        <slot name="note" />
      </div>
    </main>
  </div>
</template>

<style scoped>
.access-layout {
  display: grid;
  grid-template-columns: minmax(0, 1fr) minmax(0, 1fr);
  gap: clamp(20px, 3vw, 48px);
  min-height: 100vh;
  min-height: 100dvh;
  padding: clamp(14px, 2vw, 28px);
  background: #f3f6fc;
}

.access-intro {
  display: flex;
  flex-direction: column;
  justify-content: center;
  position: relative;
  min-width: 0;
  min-height: 620px;
  overflow: hidden;
  padding: 106px clamp(28px, 5vw, 80px) 55px;
  border: 1px solid #264273;
  border-radius: 26px;
  background:
    radial-gradient(circle, #9db9fc37 1px, transparent 1.5px) 0 0 / 20px 20px,
    radial-gradient(ellipse at 94% 12%, #2b508d 0%, transparent 67%),
    linear-gradient(150deg, #172f55, #101d38 75%);
  color: #fff;
}

.access-brand {
  position: absolute;
  top: 32px;
  left: clamp(28px, 5vw, 80px);
  display: inline-flex;
  align-items: center;
  gap: 11px;
  color: #fff;
  font-size: 15px;
  font-weight: 700;
  text-decoration: none;
}

.access-brand:hover { color: #d8e5ff; }
.access-brand:focus-visible { outline-color: #c1d4ff; }

.access-mark {
  display: grid;
  place-items: center;
  width: 36px;
  height: 36px;
  border: 1px solid #9ebcff66;
  border-radius: 11px;
  background: #416dde;
  font: 700 17px var(--mono);
}

.access-heading {
  color: #f6f8ff;
  font-size: clamp(32px, 4.4vw, 67px);
  font-weight: 760;
  line-height: 1.16;
}

.access-copy > p + p {
  max-width: 30ch;
  margin-top: 18px;
  color: #c5d4f3;
  font-size: 14px;
  line-height: 1.7;
}

.access-art {
  display: flex;
  align-items: center;
  gap: clamp(10px, 2vw, 28px);
  margin-top: 42px;
}

.access-pad {
  display: grid;
  place-items: center;
  width: clamp(98px, 12vw, 172px);
  aspect-ratio: 1;
  border: 1px solid #bcd1ff9c;
  border-radius: 16px;
  background:
    linear-gradient(#8eade22b 1px, transparent 1px) center / 15px 15px,
    linear-gradient(90deg, #8eade22b 1px, transparent 1px) center / 15px 15px,
    #deebff;
  color: #233f7e;
  box-shadow: 0 10px 28px #08152b40;
}

.access-pad span {
  transform: rotate(-12deg);
  font: italic 700 clamp(62px, 8vw, 116px)/1 'Segoe Print', 'Comic Sans MS', cursive;
}

.access-arrow { color: #a9c3f8; font-size: 27px; }

.access-output {
  display: grid;
  gap: 4px;
  padding: clamp(12px, 2vw, 24px);
  border: 1px solid #92b4fd55;
  border-radius: 14px;
  background: #293f66e6;
  color: #d7e4ff;
  white-space: nowrap;
}

.access-output b { font: 650 clamp(26px, 3vw, 42px)/1 var(--mono); }

.access-main { display: grid; align-content: center; justify-items: center; min-width: 0; }

.access-card {
  width: min(100%, 448px);
  padding: clamp(24px, 3vw, 44px);
  border: 1px solid #e0e8f7;
  border-radius: 22px;
  background: #fff;
  box-shadow: 0 16px 48px #223b6810;
}

.access-card h1 { font-size: clamp(24px, 2.6vw, 34px); line-height: 1.2; }
.access-description { margin: 10px 0 25px; color: var(--ink-3); font-size: 14px; }

.access-card :deep(.access-submit) { width: 100%; min-height: 44px; margin-top: 5px; }
.access-card :deep(.access-note) { margin-top: 14px; color: var(--ink-3); font-size: 12px; }

.access-links {
  display: flex;
  flex-wrap: wrap;
  justify-content: space-between;
  gap: 8px 16px;
  margin-top: 22px;
  padding-top: 18px;
  border-top: 1px solid #e6edf8;
  font-size: 13px;
}

.access-links :slotted(a) { color: var(--ink-3); text-decoration: none; }
.access-links :slotted(a:first-child) { color: var(--accent); font-weight: 650; }
.access-links :slotted(a:hover) { color: var(--accent-deep); text-decoration: underline; }

@media (max-width: 760px) {
  .access-layout { grid-template-columns: minmax(0, 1fr); align-content: start; }
  .access-intro { min-height: 215px; padding: 76px 22px 24px; border-radius: 18px; }
  .access-brand { top: 18px; left: 22px; }
  .access-heading { font-size: clamp(25px, 5vw, 36px); }
  .access-heading br { display: none; }
  .access-copy > p + p { margin-top: 9px; }
  .access-art { display: none; }
  .access-card { border-radius: 18px; }
}
</style>
