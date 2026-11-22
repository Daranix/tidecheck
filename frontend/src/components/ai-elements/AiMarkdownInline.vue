<script setup lang="ts">
import {
  getChildTokens,
  hasNestedTokens,
  isCheckboxToken,
  isCodespanToken,
  isDelToken,
  isEmToken,
  isEscapeToken,
  isHtmlToken,
  isImageToken,
  isLinkToken,
  isSafeMarkdownHref,
  isStrongToken,
  isTextToken,
  type Token,
} from '@/lib/markdown'

defineOptions({
  name: 'AiMarkdownInline',
})

const { tokens } = defineProps<{
  tokens: Token[]
}>()
</script>

<template>
  <template v-for="(token, idx) in tokens" :key="idx">
    <AiMarkdownInline v-if="isTextToken(token) && token.tokens?.length" :tokens="token.tokens" />
    <template v-else-if="isTextToken(token) || isEscapeToken(token)">{{ token.text }}</template>
    <code
      v-else-if="isCodespanToken(token)"
      class="rounded bg-muted px-1.5 py-0.5 font-mono text-[0.85em] text-foreground"
    >{{ token.text }}</code>
    <strong v-else-if="isStrongToken(token)" class="font-semibold text-foreground">
      <AiMarkdownInline :tokens="getChildTokens(token)" />
    </strong>
    <em v-else-if="isEmToken(token)" class="italic">
      <AiMarkdownInline :tokens="getChildTokens(token)" />
    </em>
    <del v-else-if="isDelToken(token)" class="line-through opacity-75">
      <AiMarkdownInline :tokens="getChildTokens(token)" />
    </del>
    <template v-else-if="isLinkToken(token)">
      <a
        v-if="isSafeMarkdownHref(token.href)"
        :href="token.href"
        :title="token.title ?? undefined"
        target="_blank"
        rel="noopener noreferrer"
        class="font-medium text-primary underline underline-offset-2 hover:text-primary/80"
      >
        <AiMarkdownInline :tokens="getChildTokens(token)" />
      </a>
      <AiMarkdownInline v-else :tokens="getChildTokens(token)" />
    </template>
    <template v-else-if="isImageToken(token)">{{ token.text || token.raw }}</template>
    <input
      v-else-if="isCheckboxToken(token)"
      type="checkbox"
      disabled
      :checked="token.checked"
      aria-label="Task status"
      class="mr-1.5 align-middle accent-primary"
    />
    <br v-else-if="token.type === 'br'" />
    <template v-else-if="isHtmlToken(token)">{{ token.raw }}</template>
    <AiMarkdownInline v-else-if="hasNestedTokens(token)" :tokens="token.tokens" />
    <template v-else>{{ token.raw }}</template>
  </template>
</template>
