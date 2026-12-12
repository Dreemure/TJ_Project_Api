package com.tjxt.tjmedia.Service.Impl;

import com.baomidou.mybatisplus.extension.conditions.query.LambdaQueryChainWrapper;
import com.tjxt.tjcommon.Exceptions.ForbiddenException;
import com.tjxt.tjcommon.Utils.UserContext;
import com.tjxt.tjmedia.Entity.Media;
import com.tjxt.tjmedia.Mapper.MediaMapper;
import com.tjxt.tjmedia.Model.Dto.MediaUploadResultDTO;
import com.tjxt.tjmedia.Storage.IMediaStorage;
import com.tjxt.tjmedia.Utils.FileAccessGuard;
import com.tjxt.tjmicroservice.Client.CourseGrpcClient;
import com.tjxt.tjmicroservice.Client.LearningGrpcClient;
import com.tjxt.tjmicroservice.Client.UserGrpcClient;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.util.ReflectionTestUtils;

import java.io.Serializable;
import java.util.Arrays;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 媒资登记写入归属、删除时按归属校验。
 */
@ExtendWith(MockitoExtension.class)
class MediaServiceImplTest {

    @Mock
    private MediaMapper mediaMapper;

    @Mock
    private IMediaStorage mediaStorage;

    @Mock
    private CourseGrpcClient courseClient;

    @Mock
    private LearningGrpcClient learningClient;

    @Mock
    private UserGrpcClient userClient;

    private MediaServiceImpl service;

    @BeforeEach
    void setUp() {
        service = new MediaServiceImpl(mediaStorage, courseClient, learningClient, userClient, new FileAccessGuard());
        ReflectionTestUtils.setField(service, "baseMapper", mediaMapper);
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
        UserContext.removeUser();
    }

    @Test
    void registerMediaWritesCurrentUserAsOwner() {
        UserContext.setUser(7L);
        when(mediaStorage.queryMediaInfos("f1"))
                .thenReturn(List.of(new Media().setFileId("f1").setFilename("v.mp4")));
        // lambdaQuery() 要从 mapper 代理取实体类型，mock mapper 上走不通，改成桩掉查询链
        MediaServiceImpl saveService = spy(service);
        @SuppressWarnings("unchecked")
        LambdaQueryChainWrapper<Media> chain = mock(LambdaQueryChainWrapper.class);
        doReturn(chain).when(saveService).lambdaQuery();
        when(chain.eq(any(), any())).thenReturn(chain);
        when(chain.one()).thenReturn(null);
        MediaUploadResultDTO result = new MediaUploadResultDTO();
        result.setFileId("f1");

        saveService.save(result);

        ArgumentCaptor<Media> captor = ArgumentCaptor.forClass(Media.class);
        verify(mediaMapper).insert(captor.capture());
        assertThat(captor.getValue().getUserId()).isEqualTo(7L);
    }

    @Test
    void ownerCanDeleteOwnMedia() {
        UserContext.setUser(7L);
        when(mediaMapper.selectById(1L)).thenReturn(new Media().setId(1L).setFileId("vid-1").setUserId(7L));

        service.deleteMedia(1L);

        verify(mediaStorage).deleteFile("vid-1");
        verify(mediaMapper).deleteById((Serializable) 1L);
    }

    @Test
    void otherUserCannotDeleteMedia() {
        UserContext.setUser(8L);
        when(mediaMapper.selectById(1L)).thenReturn(new Media().setId(1L).setFileId("vid-1").setUserId(7L));

        assertThatThrownBy(() -> service.deleteMedia(1L))
                .isInstanceOf(ForbiddenException.class)
                .hasMessage("无权删除该文件");
        verify(mediaStorage, never()).deleteFile(anyString());
        verify(mediaMapper, never()).deleteById(any(Serializable.class));
    }

    @Test
    void staffCanDeleteOthersMedia() {
        login(1L, "ROLE_STAFF");
        when(mediaMapper.selectById(1L)).thenReturn(new Media().setId(1L).setFileId("vid-1").setUserId(7L));

        service.deleteMedia(1L);

        verify(mediaStorage).deleteFile("vid-1");
    }

    @Test
    void unownedMediaCannotBeDeletedByNonStaff() {
        UserContext.setUser(7L);
        when(mediaMapper.selectById(1L)).thenReturn(new Media().setId(1L).setFileId("vid-1"));

        assertThatThrownBy(() -> service.deleteMedia(1L))
                .isInstanceOf(ForbiddenException.class)
                .hasMessage("无权删除该文件");
        verify(mediaStorage, never()).deleteFile(anyString());
    }

    private static void login(Long userId, String... roles) {
        UserContext.setUser(userId);
        List<SimpleGrantedAuthority> authorities =
                Arrays.stream(roles).map(SimpleGrantedAuthority::new).toList();
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(userId, null, authorities));
    }
}
