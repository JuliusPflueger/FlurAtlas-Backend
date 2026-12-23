package com.fluratlas.marking;

import com.fluratlas.user.AppUserEntity;
import com.fluratlas.user.AppUserRepository;
import com.fluratlas.user.CurrentUserService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.web.server.ResponseStatusException;
import java.util.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class LabelUseCaseTest {
    private final JdbcTemplate jdbc=mock(JdbcTemplate.class);
    private final CurrentUserService current=mock(CurrentUserService.class);
    private final AppUserRepository users=mock(AppUserRepository.class);
    private final LabelUseCase service=new LabelUseCase(new LandLabelRepository(jdbc),current,users);
    private final Map<Long,LabelUseCase.Label> owned=new HashMap<>();
    @BeforeEach @SuppressWarnings("unchecked") void setup() {
        var user=AppUserEntity.builder().id(1L).build();
        when(current.getCurrentUser()).thenReturn(user);
        when(users.findByIdForUpdate(1L)).thenReturn(Optional.of(user));
        when(jdbc.query(anyString(),any(RowMapper.class),eq(1L),anyLong())).thenAnswer(call -> {
            var label=owned.get((Long)call.getArgument(3)); return label==null ? List.of() : List.of(label);
        });
        owned.put(10L,new LabelUseCase.Label(10L,LabelUseCase.Kind.GROUP,"Farm",0));
        owned.put(11L,new LabelUseCase.Label(11L,LabelUseCase.Kind.GROUP,"Forest",0));
        owned.put(12L,new LabelUseCase.Label(12L,LabelUseCase.Kind.TAG,"Meadow",0));
    }
    @Test void refusesForeignGroupsTagsAndRename() {
        assertThatThrownBy(() -> service.group(1L,999L)).isInstanceOf(ResponseStatusException.class).hasMessageContaining("404");
        assertThatThrownBy(() -> service.tags(1L,Set.of(999L))).isInstanceOf(ResponseStatusException.class).hasMessageContaining("404");
        assertThatThrownBy(() -> service.rename(999L,new LabelUseCase.Rename("Hidden",0))).isInstanceOf(ResponseStatusException.class).hasMessageContaining("404");
        verify(jdbc,never()).update(anyString(),any(Object[].class));
    }
    @Test void keepsGroupsAndTagsDistinctAndLimitsTagCount() {
        assertThat(service.group(1L,10L)).isEqualTo(10L);
        assertThat(service.tags(1L,Set.of(12L))).containsExactly(12L);
        assertThatThrownBy(() -> service.group(1L,12L)).isInstanceOf(ResponseStatusException.class).hasMessageContaining("400");
        assertThatThrownBy(() -> service.tags(1L,Set.of(10L))).isInstanceOf(ResponseStatusException.class).hasMessageContaining("400");
        var many=new HashSet<Long>(); for (long i=1;i<=21;i++) many.add(i);
        assertThatThrownBy(() -> service.tags(1L,many)).isInstanceOf(ResponseStatusException.class).hasMessageContaining("400");
    }
    @Test void acceptsAnOptionalOwnedReplacementAndMovesMarkings() {
        assertThatThrownBy(() -> service.delete(10L,0,10L)).isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(() -> service.delete(10L,0,999L)).isInstanceOf(ResponseStatusException.class).hasMessageContaining("404");
        service.delete(10L,0,11L);
        verify(jdbc).update(contains("set group_id=?"),eq(11L),eq(1L),eq(10L));
        verify(jdbc).update("delete from land_label where id=? and user_id=?",10L,1L);
    }
    @Test void leavesNewMarkingsUngroupedAndDoesNotCreateGroupsOnRead() {
        assertThat(service.group(1L,null)).isNull();
        assertThat(service.list()).isEmpty();
        verify(jdbc,never()).queryForObject(anyString(),eq(Long.class),any(Object[].class));
        verify(users,never()).findByIdForUpdate(anyLong());
    }
    @Test void deletingTheLastGroupRemovesAssignmentsAndKeepsMarkings() {
        service.delete(10L,0,null);
        verify(jdbc).update(contains("set group_id=?"),isNull(),eq(1L),eq(10L));
        verify(jdbc).update("delete from land_label where id=? and user_id=?",10L,1L);
        verify(jdbc,never()).update(contains("delete from land_marking where"),any(Object[].class));
    }
    @Test void detectsConcurrentLabelUpdatesAndDeletes() {
        assertThatThrownBy(() -> service.rename(10L,new LabelUseCase.Rename("Renamed",0))).isInstanceOf(ResponseStatusException.class).hasMessageContaining("409");
        assertThatThrownBy(() -> service.delete(10L,1,11L)).isInstanceOf(ResponseStatusException.class).hasMessageContaining("409");
    }
    @Test void deletesOnlyTagAssignmentsAndIncrementsAffectedMarkingVersions() {
        service.delete(12L,0,null);
        verify(jdbc).update(contains("update land_marking set version=version+1"),eq(1L),eq(12L));
        verify(jdbc).update("delete from land_marking_tag where tag_id=? and marking_id in (select id from land_marking where user_id=?)",12L,1L);
        verify(jdbc,never()).update(contains("delete from land_marking where"),any(Object[].class));
    }
}
