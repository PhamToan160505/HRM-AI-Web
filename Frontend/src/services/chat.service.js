import api from './api';

export const chatService = {
    getMyGroups: async () => {
        const response = await api.get('/api/chat/groups');
        return response.data;
    },

    getGroupMessages: async (groupId, page = 0, size = 50) => {
        const response = await api.get(`/api/chat/groups/${groupId}/messages`, {
            params: { page, size }
        });
        return response.data;
    },

    getGroupMembers: async (groupId) => {
        const response = await api.get(`/api/chat/groups/${groupId}/members`);
        return response.data;
    },

    markAsRead: async (groupId, messageId) => {
        const response = await api.post(`/api/chat/groups/${groupId}/read`, { messageId });
        return response.data;
    },

    togglePinGroup: async (groupId) => {
        const response = await api.post(`/api/chat/groups/${groupId}/pin`);
        return response.data;
    },

    createProjectGroup: async (projectId) => {
        const response = await api.post(`/api/chat/groups/project/${projectId}`);
        return response.data;
    },

    uploadAttachment: async (groupId, file) => {
        const formData = new FormData();
        formData.append('file', file);
        const response = await api.post(`/api/chat/groups/${groupId}/attachments`, formData, {
            headers: { 'Content-Type': 'multipart/form-data' }
        });
        return response.data;
    },

    toggleReaction: async (groupId, messageId, emoji) => {
        const response = await api.post(`/api/chat/groups/${groupId}/messages/${messageId}/reactions`, { emoji });
        return response.data;
    },

    togglePin: async (groupId, messageId) => {
        const response = await api.post(`/api/chat/groups/${groupId}/messages/${messageId}/pin`);
        return response.data;
    },

    getPinnedMessages: async (groupId) => {
        const response = await api.get(`/api/chat/groups/${groupId}/pinned`);
        return response.data;
    },

    searchMessages: async (groupId, q) => {
        const response = await api.get(`/api/chat/groups/${groupId}/search`, { params: { q } });
        return response.data;
    },

    getGroupMedia: async (groupId) => {
        const response = await api.get(`/api/chat/groups/${groupId}/media`);
        return response.data;
    },

    createPoll: async (groupId, payload) => {
        const response = await api.post(`/api/chat/groups/${groupId}/polls`, payload);
        return response.data;
    },

    votePoll: async (groupId, pollId, optionId) => {
        const response = await api.post(`/api/chat/groups/${groupId}/polls/${pollId}/vote`, { optionId });
        return response.data;
    },

    closePoll: async (groupId, pollId) => {
        const response = await api.post(`/api/chat/groups/${groupId}/polls/${pollId}/close`);
        return response.data;
    },

    getAddableCandidates: async (groupId, q = '') => {
        const response = await api.get(`/api/chat/groups/${groupId}/candidates`, { params: { q } });
        return response.data;
    },

    addMembers: async (groupId, userIds) => {
        const response = await api.post(`/api/chat/groups/${groupId}/members`, { userIds });
        return response.data;
    },

    removeMember: async (groupId, targetUserId) => {
        const response = await api.delete(`/api/chat/groups/${groupId}/members/${targetUserId}`);
        return response.data;
    },

    leaveGroup: async (groupId) => {
        const response = await api.post(`/api/chat/groups/${groupId}/leave`);
        return response.data;
    },

    disbandGroup: async (groupId) => {
        const response = await api.delete(`/api/chat/groups/${groupId}`);
        return response.data;
    }
};
