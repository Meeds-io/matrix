import * as matrixService from './js/MatrixService.js';

export function registerChatExtensions(chatTitle, chatUnavailableMessage) {
  const isSpaceChatEnabled = async space => {
    const room = await matrixService.getSpaceRoom(space.id);
    return room.status === 'ENABLED';
  };
  const showChatUnavailable = () => document.dispatchEvent(new CustomEvent('alert-message', {detail: {
    alertType: 'info',
    alertMessage: chatUnavailableMessage,
  }}));
  const profileExtensionAction = {
    id: 'profile-matrix-chat',
    title: chatTitle,
    icon: 'fas fa-comments',
    class: 'fas fa-comments',
    iconOnly: true,
    order: 10,
    // Evaluated synchronously by the user lists: no request for a person
    enabled: function(identity) {
      const userName = identity?.userName || identity?.username;
      if (userName) {
        return identity.enabled !== false && !identity.deleted
               && userName !== eXo.env.portal.userName
               && matrixUserId !== 'null';
      }
      return isSpaceChatEnabled(identity);
    },
    click: (profile) => {
      const userName = profile.userName || profile.username;
      if (userName) {
        matrixService.getMatrixIdOfUser(userName).then(invitedUserMatrixId => {
          if (invitedUserMatrixId) {
            matrixService.openDMRoom(eXo.env.portal.userName, userName, matrixServerName, matrixUserId, invitedUserMatrixId);
          } else {
            showChatUnavailable();
          }
        }).catch(showChatUnavailable);
      } else {
        matrixService.openSpaceRoom(profile.id);
      }
    },
  };

  if (extensionRegistry) {
    if (meedsChat?.spaceRoomsEnabled) {
      extensionRegistry.registerComponent('SpaceSettings', 'space-settings-components', {
        id: 'meeds-chat-space-settings',
        vueComponent: Vue.options.components['matrix-chat-space-settings'],
        rank: 10,
      });

      extensionRegistry.registerComponent('SpacePopover', 'space-popover-action', {
        id: 'matrix-chat-space-popover',
        isEnabled: async function (params) {
          const room = await matrixService.getSpaceRoom(params.identityId);
          return room.status === 'ENABLED';
        },
        vueComponent: Vue.options.components['matrix-popover-chat-button'],
        rank: 40,
      });
    }
    if (meedsChat?.privateRoomsEnabled) {
      extensionRegistry.registerExtension('profile-extension', 'action', profileExtensionAction);
      document.dispatchEvent(new CustomEvent('profile-extension-updated', { detail: profileExtensionAction}));
      extensionRegistry.registerComponent('UserPopover', 'user-popover-action', {
        id: 'matrix-chat-user-popover',
        vueComponent: Vue.options.components['matrix-popover-chat-button'],
        rank: 40,
      });
    }
  }
}