package com.fluratlas.marking;

import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import java.util.List;

@RestController
@RequestMapping("/api/labels")
@RequiredArgsConstructor
class LabelController {
    private final LabelUseCase labels;
    @GetMapping List<LabelUseCase.Label> list() { return labels.list(); }
    @PostMapping @ResponseStatus(HttpStatus.CREATED)
    LabelUseCase.Label create(@Valid @RequestBody LabelUseCase.Create request) { return labels.create(request); }
    @PatchMapping("/{id}")
    LabelUseCase.Label rename(@PathVariable long id,@Valid @RequestBody LabelUseCase.Rename request) { return labels.rename(id,request); }
    @DeleteMapping("/{id}") @ResponseStatus(HttpStatus.NO_CONTENT)
    void delete(@PathVariable long id,@RequestParam long version,@RequestParam(required=false) Long replacement) { labels.delete(id,version,replacement); }
}
