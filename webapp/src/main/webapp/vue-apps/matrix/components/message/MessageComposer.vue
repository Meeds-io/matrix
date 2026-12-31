<!--
 This file is part of the Meeds project (https://meeds.io/).

 Copyright (C) 2025 Meeds Association contact@meeds.io
 This program is free software; you can redistribute it and/or
 modify it under the terms of the GNU Lesser General Public
 License as published by the Free Software Foundation; either
 version 3 of the License, or (at your option) any later version.
 This program is distributed in the hope that it will be useful,
 but WITHOUT ANY WARRANTY; without even the implied warranty of
 MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the GNU
 Lesser General Public License for more details.
 You should have received a copy of the GNU Lesser General Public License
 along with this program; if not, write to the Free Software Foundation,
 Inc., 51 Franklin Street, Fifth Floor, Boston, MA  02110-1301, USA.
-->

<template>
  <v-sheet
    :max-width="composerContainerMaxWidth"
    :class="{'justify-self-center': expanded}"
    class="d-flex"
    width="100%">
    <matrix-message-upload-file-input
      v-if="!isRecording"
      :room="room"
      paste-target="messageComposerArea"
      drop-target="ChatDiscussionDrawer"
      class="me-2 mb-0_5 d-flex flex-column justify-end"
      @file-sent="setInputFocus" />
    <matrix-voice-message-recorder
      ref="voiceMessageRecorder"
      v-if="isRecording"
      :room="room"
      :expanded="expanded"
      :drawer-width="drawerWidth"
      @cancel="cancelRecording" />
    <div
      v-else
      class="flex-grow-1 no-min-width border-radius-16"
      :class="{'border-color-grey-lighten': hasReplyQuote || messageToEdit}">
      <matrix-message-reply-quote
        v-if="hasReplyQuote"
        ref="replyQuote"
        :message="targetReplyMessage"
        :room="room"
        class="background-grey-primary no-min-width mx-2 mt-2"
        read-only
        closeable
        @close="cancelReply" />
      <matrix-message-edit-banner
        v-if="messageToEdit"
        ref="editMessageBanner"
        @close="cancelEditMessage" />
      <div
        :class="{'no-border': hasReplyQuote || messageToEdit}"
        class="d-flex border-color-grey-lighten border-radius-16">
        <div
          id="messageComposerArea"
          :placeholder="$t('matrix.chat.message.label')"
          ref="messageComposerArea"
          contenteditable="true"
          class="meeds-chat-composer specific-scrollbar text-break no-border input-placeholder border-box-sizing ps-3 pe-1 py-2"
          @keypress.enter.prevent
          @blur="onInputBlur"
          @keydown.enter="checkIfMentioning"
          @keydown.enter.prevent="sendMessageWithEnter"
          @keyup="resizeComposerArea"
          @focus="onInputFocus"
          @input="onComposerInput">
        </div>
        <div class="mb-0_5 me-1 d-flex flex-column justify-end">
          <emoji-picker-button
            :icon-size="20"
            @select-emoji="insertEmojiIntoComposer" />
        </div>
      </div>
    </div>
    <div
      v-if="!isRecording"
      class="d-flex flex-column justify-end">
      <v-btn
        v-if="hasComposerContent"
        class="send-message-button ms-2 mb-0_5"
        icon
        @click="sendMessage">
        <v-icon
          color="primary"
          size="20">
          fa-paper-plane
        </v-icon>
      </v-btn>
      <v-btn
        v-else
        class="ms-2 mb-0_5"
        icon
        @click="isRecording = true">
        <v-icon
          class="icon-default-color"
          size="20">
          fa-solid fa-microphone
        </v-icon>
      </v-btn>
    </div>
    <emoji-suggester
      composer-id="messageComposerArea"
      :min-width="258"
      @select-emoji="insertEmojiIntoComposer" />
  </v-sheet>
</template>

<script>

export default {
  data() {
    return {
      isRecording: false,
      targetReplyMessage: null,
      messageToEdit: null,
      isInputFocused: false,
      composerDefaultHeight: 40,
      insertedNewLine: false,
      messageContent: null,
      typingTimeout: null,
      mentioningInProgress: false,
      isSending: false,
      sendingTypingTimeout: null,
      // changes when the input is reset, or when a reply or an edit starts or is closed
      compositionId: 0
    };
  },
  props: {
    room: {
      type: Object,
      default: null
    },
    drawerWidth: {
      type: Number,
      default: 420
    },
    expanded: {
      type: Boolean,
      default: false
    },
  },
  created() {
    document.addEventListener('matrix-message-reaction-added', this.setInputFocus);
    document.addEventListener('matrix-message-deleted', this.setInputFocus);

    this.$root.$on('edit-message', this.editMessage);
    this.$root.$on('reply-to-message', this.replyToMessage);
  },
  mounted() {
    // The '@' list is not on the page: each composer asks for it, the first one downloads it
    this.$matrixUtils.requireOnDemand('SHARED/suggester', () => {
      if (!this.isDestroyed && this.room) {
        this.initSuggester();
      }
    });
  },
  beforeDestroy() {
    this.isDestroyed = true;
    document.removeEventListener('matrix-message-reaction-added', this.setInputFocus);
    document.removeEventListener('matrix-message-deleted', this.setInputFocus);

    this.$root.$off('edit-message', this.editMessage);
    this.$root.$off('reply-to-message', this.replyToMessage);
  },
  computed: {
    hasReplyQuote() {
      return !!this.targetReplyMessage;
    },
    composerContainerMaxWidth() {
      return this.expanded && this.drawerWidth * 2 / 3 || undefined;
    },
    hasComposerContent() {
      return !!this.messageContent?.trim()?.length || this.messageToEdit || this.isSending;
    }
  },
  watch: {
    isRecording() {
      if (this.isRecording) {
        this.$nextTick(() => {
          this.$refs?.voiceMessageRecorder?.startRecording();
        });
      }
    }
  },
  methods: {
    sendMessageWithEnter(event) {
      const isMobile = this.$vuetify.breakpoint.name === 'sm'
          || this.$vuetify.breakpoint.name === 'xs'
          || this.$vuetify.breakpoint.name === 'md';
      if (event && event.keyCode === this.$chatConstants.ENTER_CODE_KEY && !this.mentioningInProgress) {
        if (event.ctrlKey || event.altKey || event.shiftKey || isMobile) {
          this.insertNewLineAtCursor();
        } else {
          this.sendMessage();
        }
      }
    },
    async replyToMessage(roomId, messages, targetMessage) {
      if (this.room?.id !== roomId) {
        return;
      }
      this.compositionId++;
      this.messageToEdit = null;
      this.$refs.messageComposerArea.innerHTML = '';
      this.targetReplyMessage = {
        ...targetMessage,
        replyTo: await this.$matrixService.buildReplyToObject(messages, targetMessage.event_id)
      };
      this.$nextTick(() => {
        this.$refs?.messageComposerArea?.focus();
      });
    },
    editMessage(roomId, message) {
      if (this.room?.id !== roomId) {
        return;
      }
      const composerArea = this.$refs.messageComposerArea;
      this.compositionId++;
      this.targetReplyMessage = null;
      this.messageToEdit = message;
      const messageContent = message.formattedMessage || message.content.formatted_body
                                                        || message.content.body ;
      composerArea.innerHTML = this.$matrixUtils.restoreMentions(messageContent);
      composerArea.focus();
      // Move the cursor to the end of the message
      const range = document.createRange();
      const selection = window.getSelection();
      range.setStart(composerArea, composerArea.childNodes.length);
      range.collapse(true);
      selection.removeAllRanges();
      selection.addRange(range);
    },
    async sendMessage() {
      if (this.isSending) {
        return;
      }

      const composer = this.$refs.messageComposerArea;
      const messageText = composer.innerText.trim();

      if (!messageText) {
        return;
      }

      // lock send action
      this.isSending = true;

      // what is sent leaves the input before any request: what is written meanwhile is the next message only
      const room = this.room;
      const sentNodes = Array.from(composer.childNodes);
      const content = composer.cloneNode(true);
      const targetReplyMessage = this.targetReplyMessage;
      const messageToEdit = this.messageToEdit;
      const compositionId = this.compositionId;
      this.resetInput();
      this.mentioningInProgress = false;

      try {
        const chatIds = await this.getMentionedChatIds(content, room);
        const message = {
          body: messageText,
          msgtype: 'm.text'
        };

        this.parseMentions(content, message, chatIds);

        if (targetReplyMessage) {
          message['m.relates_to'] = {
            'm.in_reply_to': { event_id: targetReplyMessage.event_id }
          };
        }

        if (messageToEdit) {
          message['m.new_content'] = {
            msgtype: 'm.text',
            body: message.body,
            'm.mentions': message['m.mentions'] || {}
          };
          if (message.formatted_body) {
            message['m.new_content'].formatted_body = message.formatted_body;
            message['m.new_content'].format = message.format;
          }
          message['m.relates_to'] = {
            rel_type: 'm.replace',
            event_id: messageToEdit.event_id
          };
        }

        const eventId = await this.$matrixService.sendMessage(message, room.id);
        this.$matrixService.markMessageAsRead(room.id, eventId)
          .catch(e => console.error('Failed to mark own message as read:', room.id, e));
        this.$matrixService.sendTyping(room.id, false);
        clearTimeout(this.sendingTypingTimeout);
        if (!messageToEdit) {
          this.$root.$emit('message-sent-statistics', message, room);
        }

        // only the reply or the edit that was sent is over: one started meanwhile stays
        if (this.compositionId === compositionId) {
          this.targetReplyMessage = null;
          this.messageToEdit = null;
        }
        this.$emit('scroll-to-end');
      } catch (error) {
        console.error('Failed to send message:', error);
        this.$root.$emit('alert-message', this.$t('matrix.chat.message.send.error'), 'error');
        // only where it was written: the same room, the input not reset, no reply nor edit started or closed since
        if (this.room?.id === room.id && this.compositionId === compositionId) {
          this.restoreInput(sentNodes);
        }
      } finally {
        this.isSending = false;
      }
    },
    // puts a message that is not sent back in the input, before what was written meanwhile
    restoreInput(sentNodes) {
      const composer = this.$refs.messageComposerArea;
      if (!composer) {
        return;
      }
      // on a line of its own when something was written meanwhile
      const lineBreak = composer.innerText.trim() ? [document.createElement('br')] : [];
      composer.prepend(...sentNodes, ...lineBreak);
      this.messageContent = composer.innerText;
      this.resizeComposerArea();
      if (this.isInputFocused) {
        this.$matrixUtils.placeCaretAtEnd(composer);
      }
    },
    // the chat id recorded for each user a mention names by their platform user name
    async getMentionedChatIds(composer, room) {
      const userNames = Array.from(composer.querySelectorAll('span[data-user-id]'))
        .map(span => span.getAttribute('data-user-id'))
        .filter((userName, i, a) => userName && a.indexOf(userName) === i);
      const chatIds = await Promise.all(userNames.map(userName => this.getChatId(room, userName)));
      return new Map(userNames.map((userName, i) => [userName, chatIds[i]]));
    },
    getChatId(room, userName) {
      // a space room lists its members, a direct chat carries its other participant itself
      const listed = room.spaceId
        ? room.members?.find(member => member?.userId === userName)
        : room.userId === userName && room;
      if (listed?.matrixId) {
        return listed.matrixId;
      }
      // the server is asked about a user the room holds no chat id for. Only its 404 says that none is recorded:
      // any other failure stops the send
      return this.$matrixService.getMatrixIdOfUser(userName).catch(error => {
        if (error.status === 404) {
          return null;
        }
        throw error;
      });
    },
    parseMentions(composer, message, chatIds) {
      const mentionsArray = Array.from(composer.querySelectorAll('span[data-user-id]'))
        .map(span => chatIds.get(span.getAttribute('data-user-id')))
        .filter((chatId, i, a) => chatId && a.indexOf(chatId) === i)
        .map(chatId => `@${chatId}:${matrixServerName}`);

      if (mentionsArray.length) {
        Array.from(composer.querySelectorAll('span.exo-mention')).forEach(span => {
          const userId = span.getAttribute('data-user-id');
          const userName = span.getAttribute('data-user-name');
          if (!userId || !userName) {
            return;
          }
          const parent = span.closest('span.atwho-inserted') || span;
          const chatId = chatIds.get(userId);
          if (!chatId) {
            // no chat id is recorded for this user: their name is sent without a link
            parent.replaceWith(userName);
            return;
          }
          const a = document.createElement('a');
          a.href = `https://matrix.to/#/@${chatId}:${matrixServerName}`;
          a.textContent = userName;
          parent.replaceWith(a);
        });

        const messageHTML = composer.innerHTML;

        message.format = 'org.matrix.custom.html';
        message.formatted_body = messageHTML;
        message['m.mentions'] = { user_ids: mentionsArray };
      }
    },
    resetComposer() {
      this.compositionId++;
      if (!this.$refs.messageComposerArea) {
        return;
      }
      this.resetInput();
      this.targetReplyMessage = null;
      this.messageToEdit = null;
    },
    resetInput() {
      this.resetComposerHeight();
      this.$refs.messageComposerArea.innerHTML = '';
      this.messageContent = null;
      this.insertedNewLine = false;
      this.setInputFocus();
    },
    resetComposerHeight() {
      this.$refs.messageComposerArea.style.height = `${this.composerDefaultHeight}px`;
    },
    insertEmojiIntoComposer(emoji, range = null) {
      const composer = this.$refs.messageComposerArea;
      composer.focus();
      const selection = window.getSelection();
      let insertRange = range;
      if (!insertRange) {
        if (!selection || selection.rangeCount === 0) {
          composer.innerHTML += emoji;
          this.$matrixUtils.placeCaretAtEnd(composer);
          return;
        }
        insertRange = selection.getRangeAt(0).cloneRange();
      }
      selection.removeAllRanges();

      const emojiNode = document.createTextNode(emoji);
      insertRange.deleteContents();
      insertRange.insertNode(emojiNode);

      insertRange.setStartAfter(emojiNode);
      insertRange.setEndAfter(emojiNode);
      selection.addRange(insertRange);

      // Notify Vue it's updated
      const event = new Event('input', { bubbles: true });
      composer.dispatchEvent(event);
    },
    initSuggester() {
      // Until the '@' list is downloaded, or when it cannot be, the message is typed and sent without it
      if (!$.fn.suggester) {
        return;
      }
      const $messageSuggestor = $('#messageComposerArea');
      const component = this;
      const peopleSearchCached = {};
      let lastNoResultQuery = false;
      let space = null;

      const getSpace = async (spaceId) => {
        if (!spaceId || space) {
          return space;
        }
        const url = `${eXo.env.portal.context}/${eXo.env.portal.rest}/v1/social/spaces/${spaceId}`;
        const resp = await fetch(url, { credentials: 'include' });
        return resp.ok ? (space = await resp.json()) : null;
      };

      const retrievePeople = async (url) => {
        const resp = await fetch(url, { credentials: 'include' });
        return resp.ok ? resp.json() : [];
      };

      const cacheAndCallback = (key, query, results, callback) => {
        peopleSearchCached[key] = results;
        lastNoResultQuery = results.length ? false : query;
        callback(results);
      };

      const suggesterData = {
        type: 'mix',
        suffix: '\u00A0',
        create: false,
        createOnBlur: false,
        highlight: false,
        openOnFocus: false,
        closeAfterSelect: true,
        dropdownParent: 'body',
        hideSelected: true,
        renderMenuItem(item, parent) {
          parent.data('value', item.uid);
          return `<div class="avatarSmall" style="display: inline-block;"><img src="${item.avatar}"></div> ${item.name}`;
        },
        renderItem(item) {
          return `<span class="exo-mention" data-user-id="${item.uid}" data-user-name="${item.name}"><i aria-hidden="true" class="v-icon fa" style="font-size: 14px;"></i> ${item.name}<a href="#" class="remove"><i class="uiIconClose uiIconLightGray"></i></a></span>`;
        },
        sourceProviders: ['chat:users'],
        providers: {
          'chat:users': function (query, callback) {
            (async () => {
              const cleanQuery = query?.trim().toLowerCase();
              if (!cleanQuery) {
                return callback([]);
              }

              if (
                lastNoResultQuery &&
                  cleanQuery.startsWith(lastNoResultQuery.toLowerCase()) &&
                  cleanQuery.length > lastNoResultQuery.length
              ) {
                return callback([]);
              }

              const room = component.room;
              const spaceId = room?.spaceId;
              const cacheKey = `${cleanQuery}#${spaceId || room.id}`;

              if (peopleSearchCached[cacheKey]) {
                return callback(peopleSearchCached[cacheKey]);
              }

              peopleSearchCached[cacheKey] = [];

              try {
                if (spaceId) {
                  const spaceData = await getSpace(spaceId);
                  const userName = eXo.env.portal.userName;

                  let url = `${eXo.env.portal.context}/${eXo.env.portal.rest}/social/people/suggest.json`;
                  url += `?nameToSearch=${encodeURIComponent(cleanQuery)}&typeOfRelation=member_of_space&currentUser=${encodeURIComponent(userName)}`;
                  if (spaceData?.prettyName) {
                    url += `&spaceURL=${encodeURIComponent(spaceData.prettyName)}`;
                  }

                  const users = await retrievePeople(url);
                  const results = users?.options?.map(user => ({
                    uid: user.value,
                    name: user.text,
                    avatar: user.avatarUrl,
                  })) || [];

                  return cacheAndCallback(cacheKey, cleanQuery, results, callback);

                } else {
                  // fallback when no spaceId (direct chat)
                  const participant = room.members?.find(member => member.id !== matrixUserId);
                  const memberId = participant?.id || room.dmMemberId;
                  const user = await component.$matrixService.getUserByMatrixId(memberId, room);
                  const matchedUser = user?.profile.fullname.toLowerCase().includes(cleanQuery.toLowerCase()) && user || null;
                  const results = matchedUser ? [{
                    uid: matchedUser.remoteId,
                    name: matchedUser.profile.fullname,
                    avatar: matchedUser.profile.avatar,
                  }] : [];

                  return cacheAndCallback(cacheKey, cleanQuery, results, callback);
                }
              } catch (err) {
                console.error('Suggester error:', err);
                return callback([]);
              }
            })();
          }
        }
      };
      $messageSuggestor.suggester(suggesterData);
    },
    resizeComposerArea() {
      if (this.room) {
        this.initSuggester();
      }

      const composerElement = this.$refs.messageComposerArea;
      const minHeight = this.composerDefaultHeight;
      const maxHeight = 300;

      composerElement.style.height = 'auto';
      const newHeight = composerElement.scrollHeight;

      if (newHeight < minHeight) {
        composerElement.style.height = `${minHeight}px`;
        composerElement.style.overflowY = 'hidden';
      } else if (newHeight <= maxHeight) {
        composerElement.style.height = `${newHeight}px`;
        composerElement.style.overflowY = 'hidden';
      } else {
        composerElement.style.height = `${maxHeight}px`;
        composerElement.style.overflowY = 'auto';
      }
      this.$emit('composer-resize', newHeight);
    },
    insertNewLineAtCursor() {
      const selection = window.getSelection();
      if (!selection.rangeCount) {
        return;
      }
      const range = selection.getRangeAt(0);
      const br = document.createElement('br');
      range.insertNode(br);
      range.setStartAfter(br);
      if (!this.insertedNewLine) {
        const textNode = document.createTextNode('\u00a0');
        range.insertNode(textNode);
        this.insertedNewLine = true;
      }
      range.setStartAfter(br);
      range.setEndAfter(br);
      selection.removeAllRanges();
      selection.addRange(range);
    },
    checkIfMentioning() {
      const composer = this.$refs.messageComposerArea;
      const lastChild = composer?.lastElementChild;
      const lastText = composer?.lastChild?.wholeText || '';

      this.mentioningInProgress = lastChild?.classList.contains('atwho-query') && !lastText.trim();
    },
    onComposerInput(event) {
      this.messageContent = event.target?.innerText;
      this.resizeComposerArea(event);
      if (this.sendingTypingTimeout) {
        clearTimeout(this.sendingTypingTimeout);
      }
      this.sendingTypingTimeout = setTimeout( () => {
        this.$matrixService.sendTyping(this.room.id, true);
      }, 400);

      if (this.typingTimeout) {
        clearTimeout(this.typingTimeout);
      }
      this.typingTimeout = setTimeout(() => {
        this.$matrixService.sendTyping(this.room.id, false);
      }, 3000);
    },
    setInputFocus() {
      this.$nextTick(() => {
        this.$refs?.messageComposerArea?.focus();
      });
    },
    onInputBlur() {
      this.isInputFocused = false;
      this.$emit('input-focus', this.isInputFocused);
    },
    onInputFocus(event) {
      setTimeout(() => {
        this.markRoomAsRead();
      }, 500);
      this.isInputFocused = true;
      this.$emit('input-focus', this.isInputFocused);
      this.resizeComposerArea(event);
    },
    markRoomAsRead() {
      this.$emit('mark-room-as-read', this.room?.id);
    },
    cancelReply() {
      this.compositionId++;
      this.targetReplyMessage = null;
      this.$refs?.messageComposerArea?.focus();
    },
    cancelEditMessage() {
      this.compositionId++;
      this.messageToEdit = null;
      this.$refs.messageComposerArea.innerHTML = '';
      this.$refs?.messageComposerArea?.focus();
    },
    cancelRecording() {
      this.isRecording = false;
      this.$nextTick(() => {
        this.$refs?.messageComposerArea?.focus();
      });
    }
  }
};
</script>
