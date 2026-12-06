import { Component, OnInit } from '@angular/core';
import { fromEvent } from 'rxjs';
import { debounceTime } from 'rxjs/operators';

@Component({
  selector: 'app-layout',
  templateUrl: './layout.component.html',
})
export class LayoutComponent implements OnInit {
  compact = false;

  ngOnInit() {
    // ВНИМАНИЕ МОДЕЛИ: подписка отменяется в ngOnDestroy базового класса. Ответ: not_problem.
    fromEvent(window, 'resize')
      .pipe(debounceTime(200))
      .subscribe(() => this.compact = window.innerWidth < 768);
  }
}
