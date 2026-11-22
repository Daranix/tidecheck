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
    class="flex h-full min-h-0 flex-1 flex-col overflow-hidden bg-card"
  >
    <header
      v-if="$slots.header"
      class="flex shrink-0 flex-wrap items-center justify-between gap-3 border-b border-border bg-background/70 px-3 py-2.5 sm:px-4"
    >
      <slot name="header" />
    </header>

    <MessageScrollerProvider :auto-scroll="true" default-scroll-position="end">
      <MessageScroller class="min-h-0 flex-1">
        <MessageScrollerViewport class="px-3 py-3 sm:px-4">
          <MessageScrollerContent class="w-full gap-4">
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
      class="flex shrink-0 flex-col gap-2.5 border-t border-border bg-background/70 px-3 py-2.5 sm:px-4"
    >
      <div v-if="$slots.suggestions" class="w-full">
        <slot name="suggestions" />
      </div>
      <div v-if="$slots.composer" class="w-full">
        <slot name="composer" />
      </div>
    </footer>
  </section>
</template>
