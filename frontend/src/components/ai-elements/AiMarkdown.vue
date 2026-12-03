<script setup lang="ts">
import { computed, type HTMLAttributes } from 'vue'
import {
  getChildTokens,
  getListStart,
  getTableAlignClass,
  hasNestedTokens,
  isBlockquoteToken,
  isCodeToken,
  isHeadingToken,
  isHtmlToken,
  isListToken,
  isParagraphToken,
  isTableToken,
  isTextToken,
  lexMarkdown,
  splitListItem,
  toHeadingLevel,
  type HeadingLevel,
  type Token,
} from '@/lib/markdown'
import { cn } from '@/lib/utils'
import AiMarkdownInline from './AiMarkdownInline.vue'

defineOptions({
  name: 'AiMarkdown',
})

const { content = '', tokens: preLexedTokens, class: className } = defineProps<{
  content?: string
  tokens?: Token[]
  class?: HTMLAttributes['class']
}>()

const tokens = computed<Token[]>(() => preLexedTokens ?? lexMarkdown(content))

const HEADING_CLASSES: Record<HeadingLevel, string> = {
  1: 'mt-1 text-base font-semibold tracking-tight text-foreground',
  2: 'mt-1 text-[15px] font-semibold tracking-tight text-foreground',
  3: 'mt-0.5 text-sm font-semibold text-foreground',
  4: 'text-sm font-medium text-foreground',
  5: 'text-xs font-semibold uppercase tracking-wide text-foreground',
  6: 'text-xs font-medium uppercase tracking-wide text-muted-foreground',
}
</script>

<template>
  <div data-slot="ai-markdown" :class="cn('flex min-w-0 flex-col gap-2 text-sm leading-relaxed wrap-break-word', className)">
    <template v-for="(token, idx) in tokens" :key="idx">
      <component
        :is="`h${toHeadingLevel(token.depth)}`"
        v-if="isHeadingToken(token)"
        :class="HEADING_CLASSES[toHeadingLevel(token.depth)]"
      >
        <AiMarkdownInline :tokens="getChildTokens(token)" />
      </component>

      <p v-else-if="isParagraphToken(token)">
        <AiMarkdownInline :tokens="getChildTokens(token)" />
      </p>

      <p v-else-if="isTextToken(token)">
        <AiMarkdownInline :tokens="getChildTokens(token)" />
      </p>

      <div
        v-else-if="isCodeToken(token)"
        class="overflow-hidden rounded-md border border-border bg-background/80"
      >
        <div
          v-if="token.lang?.trim()"
          class="border-b border-border bg-muted/60 px-2.5 py-1 font-mono text-[11px] uppercase tracking-wide text-muted-foreground"
        >
          {{ token.lang.trim() }}
        </div>
        <pre class="overflow-x-auto p-2.5 font-mono text-xs leading-relaxed text-foreground"><code>{{ token.text }}</code></pre>
      </div>

      <component
        :is="token.ordered ? 'ol' : 'ul'"
        v-else-if="isListToken(token)"
        :start="getListStart(token)"
        :class="cn('flex flex-col gap-1 pl-5', token.ordered ? 'list-decimal' : 'list-disc')"
      >
        <li
          v-for="(item, itemIdx) in token.items"
          :key="itemIdx"
          :class="cn('pl-0.5', item.task && 'list-none -ml-5')"
        >
          <template v-for="(split, splitIdx) in [splitListItem(item)]" :key="splitIdx">
            <span v-if="split.task" class="inline-flex items-baseline gap-1.5">
              <input
                type="checkbox"
                disabled
                :checked="split.checked"
                aria-label="Task status"
                class="translate-y-0.5 accent-primary"
              />
              <span>
                <AiMarkdownInline v-if="split.inlineTokens.length" :tokens="split.inlineTokens" />
                <AiMarkdown v-else-if="split.blockTokens.length" :tokens="split.blockTokens" />
              </span>
            </span>
            <template v-else>
              <AiMarkdownInline v-if="split.inlineTokens.length" :tokens="split.inlineTokens" />
              <AiMarkdown
                v-if="split.blockTokens.length"
                :tokens="split.blockTokens"
                :class="split.inlineTokens.length ? 'mt-1' : undefined"
              />
            </template>
            <AiMarkdown
              v-if="split.task && split.inlineTokens.length && split.blockTokens.length"
              :tokens="split.blockTokens"
              class="mt-1 pl-5"
            />
          </template>
        </li>
      </component>

      <blockquote
        v-else-if="isBlockquoteToken(token)"
        class="border-l-2 border-primary/50 pl-3 text-muted-foreground"
      >
        <AiMarkdown :tokens="token.tokens" class="text-muted-foreground" />
      </blockquote>

      <div v-else-if="isTableToken(token)" class="overflow-x-auto rounded-md border border-border">
        <table class="w-full border-collapse text-left text-xs">
          <thead class="bg-muted/60 font-medium text-foreground">
            <tr>
              <th
                v-for="(cell, hIdx) in token.header"
                :key="hIdx"
                :class="cn('border-b border-border px-2.5 py-1.5', getTableAlignClass(cell.align))"
              >
                <AiMarkdownInline :tokens="cell.tokens" />
              </th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="(row, rIdx) in token.rows" :key="rIdx" class="border-b border-border/60 last:border-b-0">
              <td
                v-for="(cell, cIdx) in row"
                :key="cIdx"
                :class="cn('px-2.5 py-1.5 align-top', getTableAlignClass(cell.align))"
              >
                <AiMarkdownInline :tokens="cell.tokens" />
              </td>
            </tr>
          </tbody>
        </table>
      </div>

      <hr v-else-if="token.type === 'hr'" class="border-border" />

      <template v-else-if="token.type === 'space' || token.type === 'def'" />

      <p v-else-if="isHtmlToken(token)" class="whitespace-pre-wrap">
        {{ token.raw }}
      </p>

      <p v-else-if="hasNestedTokens(token)">
        <AiMarkdownInline :tokens="token.tokens" />
      </p>

      <p v-else class="whitespace-pre-wrap">
        {{ token.raw }}
      </p>
    </template>
  </div>
</template>
