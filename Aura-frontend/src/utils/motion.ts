import { gsap } from 'gsap'

/** 系统开启“减少动态效果”时，不播放非必要动效（无障碍） */
export const motionReduced =
  typeof window !== 'undefined' && !!window.matchMedia?.('(prefers-reduced-motion: reduce)').matches

interface RevealOptions {
  stagger?: number
  delay?: number
  y?: number
  duration?: number
}

/**
 * 入场动画：淡入 + 轻微上移。
 * 播完后 clearProps 清掉内联样式，避免残留 transform / visibility 影响后续交互与布局。
 */
export function revealIn(targets: gsap.TweenTarget | null | undefined, options: RevealOptions = {}) {
  if (motionReduced || !targets) return null
  if (typeof targets !== 'string' && (targets as ArrayLike<unknown>).length === 0) return null
  const { stagger = 0.06, delay = 0, y = 10, duration = 0.38 } = options
  return gsap.fromTo(
    targets,
    { autoAlpha: 0, y },
    { autoAlpha: 1, y: 0, duration, delay, stagger, ease: 'power2.out', clearProps: 'opacity,visibility,transform' },
  )
}

/**
 * 数字滚动：从 from 平滑过渡到 to 并取整回调。
 * 减少动效或无需变化时直接落到终值，返回 null。
 */
export function rollNumber(
  from: number,
  to: number,
  onUpdate: (value: number) => void,
  duration = 0.7,
): gsap.core.Tween | null {
  if (motionReduced || !Number.isFinite(from) || !Number.isFinite(to) || from === to) {
    onUpdate(to)
    return null
  }
  const state = { value: from }
  return gsap.to(state, {
    value: to,
    duration,
    ease: 'power2.out',
    onUpdate: () => onUpdate(Math.round(state.value)),
  })
}
