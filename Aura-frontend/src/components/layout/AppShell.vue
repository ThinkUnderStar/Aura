<script setup lang="ts">
import { nextTick, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import { gsap } from 'gsap'
import SideNav from './SideNav.vue'
import TopBar from './TopBar.vue'
import BottomTabBar from './BottomTabBar.vue'
import { useNotificationStore } from '@/stores/notification'
import { motionReduced } from '@/utils/motion'

const notif = useNotificationStore()
const route = useRoute()
const mainRef = ref<HTMLElement | null>(null)

// 路由切换：主内容区轻淡入，减少动效时不播放
let pageTween: gsap.core.Tween | null = null
watch(
  () => route.path,
  async () => {
    if (motionReduced) return
    await nextTick()
    const el = mainRef.value?.firstElementChild as HTMLElement | null
    if (!el) return
    // 页面内部自带分段入场动画时（data-reveal），不再叠加整页淡入
    if (el.querySelector('[data-reveal]')) return
    pageTween?.kill()
    pageTween = gsap.fromTo(
      el,
      { autoAlpha: 0, y: 8 },
      { autoAlpha: 1, y: 0, duration: 0.3, ease: 'power2.out', clearProps: 'opacity,visibility,transform' },
    )
  },
)

// 通知角标不能只靠进通知页刷新：登录后定时轮询未读数，切回标签页时立即刷新
const POLL_MS = 30_000
let timer: number | undefined

function refreshUnread() {
  notif.refreshUnread()
}

function onVisibility() {
  if (document.visibilityState === 'visible') refreshUnread()
}

onMounted(() => {
  refreshUnread() // 进入应用立即拉一次
  timer = window.setInterval(refreshUnread, POLL_MS)
  document.addEventListener('visibilitychange', onVisibility)
})

onBeforeUnmount(() => {
  if (timer !== undefined) window.clearInterval(timer)
  document.removeEventListener('visibilitychange', onVisibility)
  pageTween?.kill()
})
</script>

<template>
  <div class="flex h-screen overflow-hidden">
    <SideNav class="hidden md:flex" />
    <div class="flex min-w-0 flex-1 flex-col">
      <TopBar />
      <main ref="mainRef" class="flex-1 overflow-y-auto pb-20 md:pb-0">
        <KeepAlive include="ChatView">
          <router-view />
        </KeepAlive>
      </main>
    </div>
    <BottomTabBar class="md:hidden" />
  </div>
</template>
