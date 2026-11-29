<script setup lang="ts">
import type { PrimitiveProps } from "reka-ui"
import type { HTMLAttributes } from "vue"
import type { ButtonVariants } from "."
import { cn } from "cn"
import { Primitive } from "reka-ui"
import { computed, useAttrs } from "vue"
import { Tooltip, TooltipContent, TooltipTrigger } from "@/components/ui/tooltip"
import { buttonVariants } from "."

interface Props extends PrimitiveProps {
  variant?: ButtonVariants["variant"]
  size?: ButtonVariants["size"]
  class?: HTMLAttributes["class"]
}

defineOptions({ inheritAttrs: false })

const props = withDefaults(defineProps<Props>(), {
  as: "button",
})
const attrs = useAttrs()

const tooltip = computed(() => {
  const title = typeof attrs.title === "string" ? attrs.title : undefined
  const ariaLabel = typeof attrs["aria-label"] === "string" ? attrs["aria-label"] : undefined
  if (props.size !== "icon" && props.size !== "icon-xs" && props.size !== "icon-sm") {
    return undefined
  }
  return title ?? ariaLabel
})

</script>

<template>
  <Tooltip v-if="tooltip">
    <TooltipTrigger as-child>
      <Primitive
        v-bind="$attrs"
        data-slot="button"
        :data-variant="variant"
        :data-size="size"
        :as="as"
        :as-child="asChild"
        :class="cn(buttonVariants({ variant, size }), props.class)"
        :title="undefined"
      >
        <slot />
      </Primitive>
    </TooltipTrigger>
    <TooltipContent>{{ tooltip }}</TooltipContent>
  </Tooltip>
  <Primitive
    v-else
    v-bind="$attrs"
    data-slot="button"
    :data-variant="variant"
    :data-size="size"
    :as="as"
    :as-child="asChild"
    :class="cn(buttonVariants({ variant, size }), props.class)"
    :title="undefined"
  >
    <slot />
  </Primitive>
</template>
