package com.tjxt.tjmedia.Service.Impl;

import com.tjxt.tjcommon.Exceptions.ForbiddenException;
import com.tjxt.tjcommon.Utils.UserContext;
import com.tjxt.tjmedia.Config.PlatformProperties;
import com.tjxt.tjmedia.Entity.File;
import com.tjxt.tjmedia.Enums.Platform;
import com.tjxt.tjmedia.Mapper.FileMapper;
import com.tjxt.tjmedia.Storage.IFileStorage;
import com.tjxt.tjmedia.Utils.FileAccessGuard;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.util.ReflectionTestUtils;

import java.io.InputStream;
import java.io.Serializable;
import java.util.Arrays;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 文件上传写入归属、删除时按归属校验。
 */
@ExtendWith(MockitoExtension.class)
class FileServiceImplTest {

    @Mock
    private FileMapper fileMapper;

    @Mock
    private IFileStorage fileStorage;

    private FileServiceImpl service;

    @BeforeEach
    void setUp() {
        PlatformProperties properties = new PlatformProperties();
        properties.setFile(Platform.ALI);
        service = new FileServiceImpl(fileStorage, properties, new FileAccessGuard());
        ReflectionTestUtils.setField(service, "baseMapper", fileMapper);
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
        UserContext.removeUser();
    }

    @Test
    void uploadFileWritesCurrentUserAsOwner() {
        UserContext.setUser(7L);
        when(fileStorage.uploadFile(anyString(), any(InputStream.class), anyLong())).thenReturn("req-1");

        service.uploadFile(new MockMultipartFile("file", "a.png", "image/png", new byte[]{1}));

        ArgumentCaptor<File> captor = ArgumentCaptor.forClass(File.class);
        verify(fileMapper).insert(captor.capture());
        assertThat(captor.getValue().getUserId()).isEqualTo(7L);
        assertThat(captor.getValue().getFilename()).isEqualTo("a.png");
    }

    @Test
    void uploadFileWithoutLoginKeepsOwnerEmpty() {
        when(fileStorage.uploadFile(anyString(), any(InputStream.class), anyLong())).thenReturn("req-2");

        service.uploadFile(new MockMultipartFile("file", "b.png", "image/png", new byte[]{1}));

        ArgumentCaptor<File> captor = ArgumentCaptor.forClass(File.class);
        verify(fileMapper).insert(captor.capture());
        assertThat(captor.getValue().getUserId()).isNull();
    }

    @Test
    void ownerCanDeleteOwnFile() {
        UserContext.setUser(7L);
        when(fileMapper.selectById(1L)).thenReturn(new File().setId(1L).setUserId(7L));

        service.deleteFile(1L);

        verify(fileMapper).deleteById((Serializable) 1L);
    }

    @Test
    void otherUserCannotDeleteFile() {
        UserContext.setUser(8L);
        when(fileMapper.selectById(1L)).thenReturn(new File().setId(1L).setUserId(7L));

        assertThatThrownBy(() -> service.deleteFile(1L))
                .isInstanceOf(ForbiddenException.class)
                .hasMessage("无权删除该文件");
        verify(fileMapper, never()).deleteById(any(Serializable.class));
    }

    @Test
    void staffCanDeleteOthersFile() {
        login(1L, "ROLE_STAFF");
        when(fileMapper.selectById(1L)).thenReturn(new File().setId(1L).setUserId(7L));

        service.deleteFile(1L);

        verify(fileMapper).deleteById((Serializable) 1L);
    }

    private static void login(Long userId, String... roles) {
        UserContext.setUser(userId);
        List<SimpleGrantedAuthority> authorities =
                Arrays.stream(roles).map(SimpleGrantedAuthority::new).toList();
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(userId, null, authorities));
    }
}
