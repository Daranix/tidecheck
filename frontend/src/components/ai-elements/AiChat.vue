<script setup lang="ts">
import {
  MessageScroller,
  MessageScrollerButton,
  MessageScrollerContent,
  MessageScrollerItem,
  MessageScrollerProvider,
  MessageScrollerViewport,
} from '@/components/ui/message-scroller'

const { messageIds = [] } = defineProps<{
  messageIds?: string[]
}>()
</script>

<template>
  <section
    data-slot="ai-chat"
    class="flex h-full min-h-0 flex-1 flex-col overflow-hidden border border-border bg-card"
  >
    <header
      v-if="$slots.header"
      class="flex shrink-0 flex-wrap items-center justify-between gap-3 border-b border-border bg-background/70 px-4 py-3"
    >
      <slot name="header" />
    </header>

    <MessageScrollerProvider :auto-scroll="true" default-scroll-position="end">
      <MessageScroller class="min-h-0 flex-1">
        <MessageScrollerViewport class="px-4 py-5 sm:px-6">
          <MessageScrollerContent class="mx-auto w-full max-w-4xl gap-6">
            <slot name="empty" v-if="messageIds.length === 0" />
            <slot v-else>
              <MessageScrollerItem
                v-for="(id, index) in messageIds"
                :key="id"
                :message-id="id"
                :scroll-anchor="index === messageIds.length - 1"
              >
                <slot name="message" :id="id" :index="index" />
              </MessageScrollerItem>
            </slot>
          </MessageScrollerContent>
        </MessageScrollerViewport>

        <MessageScrollerButton />
      </MessageScroller>
    </MessageScrollerProvider>

    <footer
      v-if="$slots.suggestions || $slots.composer"
      class="flex shrink-0 flex-col gap-3 border-t border-border bg-background/70 px-4 py-3 sm:px-6"
    >
      <div v-if="$slots.suggestions" class="mx-auto w-full max-w-4xl">
        <slot name="suggestions" />
      </div>
      <div v-if="$slots.composer" class="mx-auto w-full max-w-4xl">
        <slot name="composer" />
      </div>
    </footer>
  </section>
</template>
