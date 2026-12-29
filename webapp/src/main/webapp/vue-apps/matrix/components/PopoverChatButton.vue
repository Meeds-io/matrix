<template>    
  <v-tooltip
    v-if="displayed"
    bottom>
    <template #activator="{ on, attrs }">
      <div
        v-bind="attrs"
        v-on="on">
        <v-btn
          :ripple="false"
          :id="`chat${identityType}${identityId}`"
          :key="`chat${identityType}${identityId}`"
          icon
          @click="openChatDrawer($event)">
          <v-icon size="18">fas fa-comments</v-icon>
        </v-btn>
      </div>
    </template>
    <span>
      {{ $t('meeds.chat.send.message') }}
    </span>
  </v-tooltip>
</template>
<script>
export default {
  props: {
    identityType: {
      type: String,
      default: '',
    },
    identityId: {
      type: String,
      default: ''
    }
  },
  data: () => ({
    displayed: false,
  }),
  async created() {
    if (this.identityType === 'space') {
      const space = await this.$spaceService.getSpaceById(this.identityId, 'extendedProperties');
      if (!space?.extendedProperties || (space?.extendedProperties['meeds.chat.authorized']
                                       && space?.extendedProperties['meeds.chat.authorized'] === 'true')) {
        const room = await this.$matrixService.getSpaceRoom(this.identityId);
        this.displayed = room.status === 'ENABLED';
      }
    } else {
      // the same condition on the viewer as on a user card
      this.displayed = matrixUserId !== 'null';
    }
  },
  methods: {
    openChatDrawer(event) {
      event.preventDefault();
      event.stopPropagation();
      if(this.identityType === 'USER_TIPTIP') {
        // the identity id of a user popover is the username
        this.$matrixService.openChatWithPerson(this.identityId, this.$t('matrix.chat.open.unavailable'));
      } else if (this.identityType === 'space'){
        this.$matrixService.openSpaceRoom(this.identityId);
      }
    },
  }
};
</script>
