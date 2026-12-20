package com.fluratlas.marking;

import com.fluratlas.user.AppUserRepository;
import com.fluratlas.user.CurrentUserService;
import jakarta.validation.constraints.*;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.HttpStatus;
import java.util.*;

@Service
@RequiredArgsConstructor
class LabelUseCase {
    enum Kind { GROUP, TAG }
    record Label(long id, Kind kind, String name, long version) {}
    record Create(@NotNull Kind kind, @NotBlank @Size(max=80) String name) {}
    record Rename(@NotBlank @Size(max=80) String name, @PositiveOrZero long version) {}
    private final LandLabelRepository repository;
    private final CurrentUserService currentUser;
    private final AppUserRepository users;

    private long userId() { return currentUser.getCurrentUser().getId(); }
    private void lock(long user) {
        users.findByIdForUpdate(user).orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED));
    }
    private List<Label> labels(long user) {
        return repository.list(user);
    }
    @Transactional
    public List<Label> list() {
        long user=userId(); lock(user); ensureGroup(user); return labels(user);
    }
    private long ensureGroup(long user) {
        return repository.firstGroup(user).orElseGet(() -> repository.insert(user,Kind.GROUP,"Allgemein"));
    }
    @Transactional
    public Label create(Create request) {
        long user=userId(); lock(user);
        if (labels(user).size()>=200) throw new ResponseStatusException(HttpStatus.CONFLICT,"Label limit reached");
        String name=clean(request.name());
        long id=repository.insert(user,request.kind(),name);
        return new Label(id,request.kind(),name,0);
    }
    @Transactional
    public Label rename(long id, Rename request) {
        long user=userId(); lock(user);
        var label=find(user,id);
        if (!repository.rename(user,id,request.version(),clean(request.name()))) throw new ResponseStatusException(HttpStatus.CONFLICT);
        return new Label(id,label.kind(),clean(request.name()),request.version()+1);
    }
    @Transactional
    public void delete(long id,long version,Long replacement) {
        long user=userId(); lock(user);
        var label=find(user,id);
        if (label.version()!=version) throw new ResponseStatusException(HttpStatus.CONFLICT);
        if (label.kind()==Kind.GROUP) {
            if (replacement==null || replacement==id || find(user,replacement).kind()!=Kind.GROUP)
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Replacement group required");
            repository.moveGroup(user,id,replacement);
        } else {
            repository.removeTag(user,id);
        }
        repository.delete(user,id);
    }
    long group(long user,Long id) {
        long group=id==null ? ensureGroup(user) : id;
        if (find(user,group).kind()!=Kind.GROUP) throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        return group;
    }
    Set<Long> tags(long user,Set<Long> ids) {
        var result=ids==null ? Set.<Long>of() : Set.copyOf(ids);
        if (result.size()>20) throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        for (Long id:result) if (find(user,id).kind()!=Kind.TAG) throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        return result;
    }
    private Label find(long user,long id) {
        return repository.find(user,id)
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    }
    private String clean(String name) {
        String value=name.strip();
        if (value.isBlank() || value.length()>80 || value.codePoints().anyMatch(Character::isISOControl))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        return value;
    }
}
