<script setup lang="ts">
import { watch, onBeforeUnmount } from 'vue'
import { gsap } from 'gsap'
import AppIcon from './AppIcon.vue'
import { motionReduced } from '@/utils/motion'

const props = withDefaults(defineProps<{ open: boolean; title?: string; width?: string }>(), {
  width: 'max-w-md',
})
const emit = defineEmits<{ (e: 'close'): void }>()

function onEnter(el: Element, done: () => void) {
  if (motionReduced) return done()
  const panel = el.querySelector('[data-modal-panel]')
  gsap.killTweensOf([el, panel].filter(Boolean))
  const tl = gsap.timeline({ onComplete: done })
  tl.fromTo(el, { autoAlpha: 0 }, { autoAlpha: 1, duration: 0.18, ease: 'power1.out' })
  if (panel) {
    tl.fromTo(
      panel,
      { autoAlpha: 0, y: 12, scale: 0.985 },
      { autoAlpha: 1, y: 0, scale: 1, duration: 0.28, ease: 'power3.out' },
      0,
    )
  }
}

function onLeave(el: Element, done: () => void) {
  if (motionReduced) return done()
  gsap.killTweensOf(el)
  gsap.to(el, { autoAlpha: 0, duration: 0.16, ease: 'power1.in', onComplete: done })
}

function onKey(e: KeyboardEvent) {
  if (e.key === 'Escape') emit('close')
}
watch(
  () => props.open,
  (v) => {
    if (v) document.addEventListener('keydown', onKey)
    else document.removeEventListener('keydown', onKey)
  },
)
onBeforeUnmount(() => document.removeEventListener('keydown', onKey))
</script>

<template>
  <Teleport to="body">
    <Transition :css="false" @enter="onEnter" @leave="onLeave">
      <div
        v-if="open"
        class="fixed inset-0 z-50 flex items-end justify-center bg-black/20 p-0 sm:items-center sm:p-4"
        @click.self="emit('close')"
      >
        <div
          data-modal-panel
          class="w-full rounded-t-lg border border-line bg-surface shadow-lift sm:rounded-lg"
          :class="width"
        >
          <div v-if="title" class="flex items-center justify-between border-b border-line px-5 py-4">
            <h3 class="text-sm font-medium text-ink">{{ title }}</h3>
            <button class="btn-ghost -mr-2 p-1.5" @click="emit('close')">
              <AppIcon name="x" :size="16" />
            </button>
          </div>
          <div class="p-5">
            <slot />
          </div>
        </div>
      </div>
    </Transition>
  </Teleport>
</template>
