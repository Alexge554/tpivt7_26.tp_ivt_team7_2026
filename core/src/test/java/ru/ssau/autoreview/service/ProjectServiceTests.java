package ru.ssau.autoreview.service;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.BeanUtils;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import ru.ssau.autoreview.dto.github.RepositoryItem;
import ru.ssau.autoreview.dto.project.CreateProjectRequest;
import ru.ssau.autoreview.dto.project.ProjectItem;
import ru.ssau.autoreview.entity.User;
import ru.ssau.autoreview.github.GithubException;
import ru.ssau.autoreview.github.GithubRepositoryClient;
import ru.ssau.autoreview.repository.AnalysisRepository;
import ru.ssau.autoreview.repository.ProjectRepository;
import ru.ssau.autoreview.repository.UserRepository;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

class ProjectServiceTests {
    private final UUID userId = UUID.randomUUID();
    private ProjectRepository projects;
    private UserRepository users;
    private GithubRepositoryClient github;
    private ProjectWriter writer;
    private ProjectService service;

    @BeforeEach
    void setUp() {
        projects = mock(ProjectRepository.class);
        users = mock(UserRepository.class);
        github = mock(GithubRepositoryClient.class);
        writer = mock(ProjectWriter.class);
        service = new ProjectService(projects, mock(AnalysisRepository.class), users, github, writer);
        var user = BeanUtils.instantiateClass(User.class);
        user.setId(userId);
        user.setGithubId(42L);
        user.setLogin("developer");
        when(users.findById(userId)).thenReturn(Optional.of(user));
    }

    @Test
    void createTrimsNameUsesCanonicalRepositoryAndChecksGithubBeforeSaving() {
        when(github.verify("acme/shop-backend", "developer", 42L)).thenReturn(new RepositoryItem("acme/Shop-Backend", true));
        var created = new ProjectItem(UUID.randomUUID(), "shop-backend", "acme/Shop-Backend", null, null, Instant.EPOCH);
        when(writer.insert(userId, "shop-backend", "acme/Shop-Backend")).thenReturn(created);

        assertSame(created, service.create(userId, new CreateProjectRequest("  shop-backend  ", "acme/shop-backend")));

        var order = inOrder(projects, github, writer);
        order.verify(projects).existsByOwner_IdAndNameIgnoreCase(userId, "shop-backend");
        order.verify(github).verify("acme/shop-backend", "developer", 42L);
        order.verify(writer).insert(userId, "shop-backend", "acme/Shop-Backend");
    }

    @Test
    void duplicateNameIsConflictWithoutCallingGithub() {
        when(projects.existsByOwner_IdAndNameIgnoreCase(userId, "Shop")).thenReturn(true);
        assertThrows(ProjectNameTakenException.class, () -> service.create(userId, new CreateProjectRequest("Shop", "acme/repo")));
        verifyNoInteractions(github, writer);
    }

    @Test
    void unavailableRepositoryIsNotSaved() {
        when(github.verify(anyString(), anyString(), anyLong())).thenThrow(GithubException.repositoryUnavailable());
        assertEquals("app_not_installed", assertThrows(GithubException.class,
                () -> service.create(userId, new CreateProjectRequest("Shop", "acme/repo"))).code());
        verifyNoInteractions(writer);
    }

    @Test
    void uniqueIndexRaceIsReportedAsDuplicateName() {
        when(github.verify(anyString(), anyString(), anyLong())).thenReturn(new RepositoryItem("acme/repo", false));
        when(writer.insert(any(), anyString(), anyString())).thenThrow(new DataIntegrityViolationException("uk_projects_owner_name"));
        assertThrows(ProjectNameTakenException.class, () -> service.create(userId, new CreateProjectRequest("Shop", "acme/repo")));
    }

    @Test
    void listWithoutQueryUsesRecentOrderAndSearchEscapesWildcards() {
        when(projects.findAllByOwner_IdOrderByLastAnalysisAtDesc(userId, PageRequest.of(1, 10)))
                .thenReturn(new PageImpl<>(List.of(), PageRequest.of(1, 10), 12));
        var page = service.list(userId, "   ", 2, 10);
        assertEquals(12, page.total());
        assertEquals(2, page.page());
        assertEquals(10, page.pageSize());

        when(projects.searchByOwner(userId, "%100\\%\\_shop\\\\%", PageRequest.of(0, 50)))
                .thenReturn(new PageImpl<>(List.of()));
        assertEquals(0, service.list(userId, " 100%_SHOP\\ ", 1, 50).total());
        verify(projects).searchByOwner(userId, "%100\\%\\_shop\\\\%", PageRequest.of(0, 50));
    }

    @Test
    void listRejectsBadPagingAndLongQuery() {
        assertThrows(IllegalArgumentException.class, () -> service.list(userId, "", 0, 50));
        assertThrows(IllegalArgumentException.class, () -> service.list(userId, "", 1, 101));
        assertThrows(IllegalArgumentException.class, () -> service.list(userId, "x".repeat(101), 1, 50));
        verifyNoInteractions(projects);
    }
}
