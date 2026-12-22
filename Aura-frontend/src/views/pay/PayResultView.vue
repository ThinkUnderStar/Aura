<script setup lang="ts">
import { computed } from 'vue'
import { useRouter } from 'vue-router'
import { useThemeStore } from '@/stores/theme'
import { resolveAuraLogo } from '@/utils/auraLogo'
import AppIcon from '@/components/ui/AppIcon.vue'

const router = useRouter()
const theme = useThemeStore()
const brandLogo = computed(() => resolveAuraLogo(theme.isDark))
</script>

<template>
  <div class="flex min-h-screen items-center justify-center px-4 py-12">
    <div class="w-full max-w-sm">
      <!-- 品牌 -->
      <div class="mb-8 text-center">
        <div class="mx-auto mb-3 flex h-10 w-10 items-center justify-center overflow-hidden rounded-md bg-surface-muted p-1.5">
          <img :src="brandLogo" alt="Aura" class="h-full w-full object-contain" />
        </div>
        <h1 class="font-serif text-xl tracking-tight text-ink">Aura</h1>
      </div>

      <div class="card px-6 py-8 text-center">
        <div class="mx-auto mb-4 flex h-14 w-14 items-center justify-center rounded-full bg-green-bg text-green-text">
          <AppIcon name="check" :size="28" />
        </div>
        <h2 class="font-serif text-xl tracking-tight text-ink">支付成功</h2>
        <p class="mt-2 text-sm text-muted">充值积分将在支付宝确认后自动到账</p>
        <p class="mt-1 text-xs text-faint">可在个人中心查看积分余额与充值记录</p>

        <div class="mt-6 flex flex-col gap-2">
          <button class="btn-primary w-full !py-2.5" @click="router.push('/profile')">查看我的积分</button>
          <button class="btn-ghost w-full" @click="router.push('/chat')">返回对话</button>
        </div>
      </div>
    </div>
  </div>
</template>
