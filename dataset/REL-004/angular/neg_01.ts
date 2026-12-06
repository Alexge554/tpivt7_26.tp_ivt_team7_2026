import { Component, DestroyRef, OnInit, inject } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { interval } from 'rxjs';

@Component({
  selector: 'app-ticker',
  template: '<span>{{ counter }}</span>',
})
export class TickerComponent implements OnInit {
  private destroyRef = inject(DestroyRef);
  counter = 0;

  ngOnInit() {
    interval(1000)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe(n => this.counter = n);
  }
}
