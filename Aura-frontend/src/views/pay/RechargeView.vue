<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, onMounted, ref } from 'vue'
import { gsap } from 'gsap'
import { payApi } from '@/api'
import { motionReduced, revealIn, rollNumber } from '@/utils/motion'
import type { PaymentOrderVO } from '@/types'
import { useAuthStore } from '@/stores/auth'
import { toast } from '@/stores/toast'
import { formatTime } from '@/utils/format'
import AppIcon from '@/components/ui/AppIcon.vue'
import AppBadge from '@/components/ui/AppBadge.vue'
import AppPagination from '@/components/ui/AppPagination.vue'

const auth = useAuthStore()

const POINTS_PER_YUAN = 100
const QUICK_AMOUNTS = [10, 50, 100, 500]

const rechargeAmount = ref('')
const recharging = ref(false)
const refreshingPoints = ref(false)
const loadingOrders = ref(false)
const orders = ref<PaymentOrderVO[]>([])
const page = ref(1)
const total = ref(0)
const PAGE_SIZE = 10

const points = computed(() => auth.user?.points ?? 0)
// 积分展示用滚动数字（减少动效时直接显示终值）
const displayedPoints = ref(motionReduced ? points.value : 0)
const pageRef = ref<HTMLElement | null>(null)
const ordersRef = ref<HTMLElement | null>(null)
let pointsTween: gsap.core.Tween | null = null
let revealCtx: gsap.Context | null = null
let ordersTween: gsap.core.Tween | null = null

function rollPoints(to: number, from = displayedPoints.value) {
  pointsTween?.kill()
  pointsTween = rollNumber(from, to, (v) => {
    displayedPoints.value = v
  }, 0.8)
}

const estimatedPoints = computed(() => {
  const amount = Number(rechargeAmount.value)
  if (!Number.isFinite(amount) || amount <= 0) return 0
  return Math.floor(amount * POINTS_PER_YUAN)
})

function pickAmount(amount: number) {
  rechargeAmount.value = String(amount)
}

async function refreshPoints() {
  refreshingPoints.value = true
  try {
    const { data } = await payApi.points()
    if (data.code === 200 && data.data != null) {
      const next = data.data
      const prev = auth.user?.points ?? next
      auth.updateUser({ points: next })
      if (next !== prev) rollPoints(next, prev)
    }
  } catch {
    /* 拦截器已提示 */
  } finally {
    refreshingPoints.value = false
  }
}

async function loadOrders(target = page.value) {
  loadingOrders.value = true
  try {
    const { data } = await payApi.orders(target, PAGE_SIZE)
    if (data.code === 200 && data.data) {
      const payload = data.data as unknown
      if (Array.isArray(payload)) {
        // 兼容：旧后端 /pay/orders 返回完整订单数组而非分页对象，前端本地分页兜底
        const list = payload as PaymentOrderVO[]
        total.value = list.length
        orders.value = list.slice((target - 1) * PAGE_SIZE, target * PAGE_SIZE)
        page.value = target
      } else {
        const p = payload as { records?: PaymentOrderVO[]; total?: number; current?: number }
        orders.value = Array.isArray(p.records) ? p.records : []
        total.value = p.total ?? 0
        page.value = p.current ?? target
      }
    }
  } catch {
    /* 拦截器已提示 */
  } finally {
    loadingOrders.value = false
  }
}

function changePage(p: number) {
  loadOrders(p).then(playOrderRows)
}

// 翻页后订单行依次淡入
async function playOrderRows() {
  await nextTick()
  ordersTween?.kill()
  ordersTween = revealIn(ordersRef.value?.querySelectorAll('[data-order-row]'), {
    stagger: 0.025,
    y: 6,
    duration: 0.28,
  })
}

async function recharge() {
  const amount = Number(rechargeAmount.value)
  if (!Number.isFinite(amount) || amount < 0.01 || amount > 10000) {
    toast.error('请输入 0.01 ~ 10000 之间的充值金额')
    return
  }
  recharging.value = true
  try {
    const { data } = await payApi.recharge(amount)
    if (data.code !== 200 || !data.data) {
      toast.error(data.msg || '下单失败')
      return
    }
    // 将支付宝已签名的表单写入 DOM 并自动提交，跳转到收银台
    const box = document.createElement('div')
    box.style.display = 'none'
    box.innerHTML = data.data.payForm
    document.body.appendChild(box)
    const form = box.querySelector('form')
    if (!form) {
      box.remove()
      toast.error('支付表单生成失败')
      return
    }
    form.submit()
  } catch {
    /* 拦截器已提示 */
  } finally {
    recharging.value = false
  }
}

function orderStatusText(status: number) {
  return status === 1 ? '已支付' : status === 2 ? '已关闭' : '待支付'
}

function orderStatusTone(status: number): 'green' | 'yellow' | 'gray' {
  return status === 1 ? 'green' : status === 2 ? 'gray' : 'yellow'
}

async function refreshAll() {
  await Promise.all([refreshPoints(), loadOrders()])
}

onMounted(() => {
  refreshAll()
  // 积分从 0 滚动到当前值；标题与卡片依次淡入
  rollPoints(points.value, 0)
  if (pageRef.value) {
    revealCtx = gsap.context(() => {
      revealIn(pageRef.value!.querySelectorAll('[data-reveal]'), { stagger: 0.06 })
    }, pageRef.value)
  }
})

onBeforeUnmount(() => {
  pointsTween?.kill()
  ordersTween?.kill()
  revealCtx?.revert()
})
</script>

<template>
  <div ref="pageRef" class="mx-auto max-w-2xl px-4 py-8 md:px-8">
    <div data-reveal class="mb-6">
      <h1 class="text-lg font-medium text-ink">积分充值</h1>
      <p class="mt-1 text-sm text-faint">1 元 = {{ POINTS_PER_YUAN }} 积分，对话按实际用量消耗。</p>
    </div>

    <!-- 当前积分 -->
    <div data-reveal class="card mb-4 flex items-center justify-between p-5">
      <div class="flex items-baseline gap-2">
        <span class="text-3xl font-medium text-ink">{{ displayedPoints.toLocaleString() }}</span>
        <span class="text-sm text-faint">积分</span>
      </div>
      <button
        class="rounded-sm p-2 text-faint transition-colors hover:bg-surface-muted hover:text-ink"
        title="刷新积分"
        :disabled="refreshingPoints"
        @click="refreshPoints"
      >
        <AppIcon name="refresh" :size="15" :class="refreshingPoints ? 'animate-spin' : ''" />
      </button>
    </div>

    <!-- 充值 -->
    <div data-reveal class="card mb-4 p-5">
      <div class="grid grid-cols-4 gap-2">
        <button
          v-for="a in QUICK_AMOUNTS"
          :key="a"
          class="rounded-sm border px-3 py-2 text-sm transition-colors"
          :class="
            Number(rechargeAmount) === a
              ? 'border-line-strong bg-surface-muted font-medium text-ink'
              : 'border-line text-muted hover:border-line-strong hover:text-ink'
          "
          @click="pickAmount(a)"
        >
          ¥{{ a }}
        </button>
      </div>

      <div class="mt-3 flex gap-2">
        <input
          v-model="rechargeAmount"
          type="number"
          min="0.01"
          max="10000"
          step="0.01"
          class="input flex-1"
          placeholder="自定义金额（元）"
        />
        <button class="btn-primary shrink-0" :disabled="recharging || estimatedPoints <= 0" @click="recharge">
          <AppIcon v-if="recharging" name="refresh" :size="14" class="animate-spin" />
          去支付
        </button>
      </div>

      <p class="mt-3 text-xs text-faint">预计到账 {{ estimatedPoints.toLocaleString() }} 积分</p>
    </div>

    <!-- 充值记录 -->
    <div data-reveal class="card p-5">
      <div class="mb-1 flex items-center justify-between">
        <h3 class="text-sm font-medium text-ink">充值记录</h3>
        <button
          class="rounded-sm p-1.5 text-faint transition-colors hover:bg-surface-muted hover:text-ink"
          title="刷新记录"
          :disabled="loadingOrders"
          @click="loadOrders()"
        >
          <AppIcon name="refresh" :size="14" :class="loadingOrders ? 'animate-spin' : ''" />
        </button>
      </div>

      <p v-if="!loadingOrders && orders.length === 0" class="py-2 text-sm text-faint">暂无充值记录</p>
      <div v-else ref="ordersRef" class="divide-y divide-line">
        <div
          v-for="o in orders"
          :key="o.orderNo"
          data-order-row
          class="flex items-center justify-between gap-3 py-2 text-sm"
        >
          <div class="flex min-w-0 items-baseline gap-2">
            <span class="shrink-0 text-ink">¥{{ o.amount }} → {{ o.points }} 积分</span>
            <span class="truncate text-xs text-faint">{{ formatTime(o.createTime) }}</span>
          </div>
          <AppBadge :tone="orderStatusTone(o.status)">{{ orderStatusText(o.status) }}</AppBadge>
        </div>
      </div>

      <div v-if="total > 0" class="border-t border-line">
        <AppPagination :page="page" :total="total" :size="PAGE_SIZE" @change="changePage" />
      </div>
    </div>
  </div>
</template>
