package com.tjxt.tjaigc.Controller;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import com.tjxt.tjaigc.Config.AiProperties;
import com.tjxt.tjaigc.Entity.ChatSession;
import com.tjxt.tjaigc.Memory.MySqlChatSessionRepository;
import com.tjxt.tjaigc.Memory.RedisChatSessionRepository;
import com.tjxt.tjaigc.Model.Vo.AiCapabilitiesVO;
import com.tjxt.tjaigc.Service.IChatSessionService;
import com.tjxt.tjaigc.Service.IKnowledgeService;
import com.tjxt.tjaigc.Service.Impl.ChatSessionServiceImpl;
import com.tjxt.tjaigc.Support.SessionKeys;
import com.tjxt.tjcommon.Exceptions.*;
import com.tjxt.tjcommon.Model.Dto.LoginUserDTO;
import com.tjxt.tjmicroservice.Context.UserContext;

import org.junit.jupiter.api.*;
import org.springframework.data.redis.core.*;

class SessionSecurityTest {
    @AfterEach
    void clear() {
        UserContext.clear();
    }

    @Test
    void anotherUsersSessionIsNotReadable() {
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        MySqlChatSessionRepository repository = mock(MySqlChatSessionRepository.class);
        String id = "12345678-1234-1234-1234-123456789012";
        ChatSession session = new ChatSession();
        session.setId(id);
        when(repository.find(1L, id)).thenReturn(session);
        ChatSessionServiceImpl service =
                new ChatSessionServiceImpl(
                        redis, repository, mock(RedisChatSessionRepository.class));
        assertEquals(id, service.get(1, id).getId());
        assertThrows(BadRequestException.class, () -> service.get(2, id));
        assertThrows(BadRequestException.class, () -> SessionKeys.session(1, "../other"));
    }

    @Test
    void studentsCannotMaintainKnowledge() {
        IKnowledgeService knowledge = mock(IKnowledgeService.class);
        KnowledgeController controller = new KnowledgeController(knowledge);
        LoginUserDTO user = new LoginUserDTO();
        user.setUserId(1L);
        user.setType(2);
        user.setLoginScope("user");
        UserContext.set(user);
        assertThrows(ForbiddenException.class, controller::list);
        verifyNoInteractions(knowledge);
    }

    @Test
    void emptyKeysReportDisabledWithoutExposingConfiguration() {
        AiProperties config = new AiProperties();
        CapabilityController controller = new CapabilityController(config);
        LoginUserDTO user = new LoginUserDTO();
        user.setUserId(1L);
        UserContext.set(user);
        assertEquals(new AiCapabilitiesVO(false, false), controller.capabilities());
        assertEquals("", config.getApiKey());
        assertEquals("", config.getAudioApiKey());
    }

    @Test
    void anonymousCannotCreateSession() {
        SessionController controller = new SessionController(mock(IChatSessionService.class));
        assertThrows(UnauthorizedException.class, controller::create);
    }
}
