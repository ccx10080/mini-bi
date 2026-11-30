<template>
  <div class="mini-bi-logo">
    <svg width="26" height="24" viewBox="0 0 26 24" fill="none" xmlns="http://www.w3.org/2000/svg" aria-hidden="true">
      <rect x="1" y="13" width="6" height="10" rx="2" fill="#60A5FA" />
      <rect x="10" y="7" width="6" height="16" rx="2" fill="#3B82F6" />
      <rect x="19" y="1" width="6" height="22" rx="2" fill="var(--mini-logo-accent, #165DFF)" />
    </svg>
    <span class="brand-text">Mini <span class="brand-accent">BI</span></span>
  </div>
</template>

<style scoped>
.mini-bi-logo {
  display: inline-flex;
  align-items: center;
  gap: 8px;
  user-select: none;
}

.brand-text {
  font-size: 18px;
  font-weight: 700;
  letter-spacing: -0.3px;
  color: var(--mini-topbar-text, #1d2129);
}

.brand-accent {
  color: var(--mini-logo-accent, #165dff);
}
</style>
