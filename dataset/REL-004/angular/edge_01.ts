import { Component, OnInit } from '@angular/core';
import { interval } from 'rxjs';
import { BaseComponent } from '../shared/base.component';

// BaseComponent хранит this.subscriptions и вызывает this.subscriptions.unsubscribe() в ngOnDestroy.
@Component({
  selector: 'app-status',
  template: '<span>{{ seconds }}</span>',
})
export class StatusComponent extends BaseComponent implements OnInit {
  seconds = 0;

  ngOnInit() {
    this.subscriptions.add(interval(1000).subscribe(() => this.seconds++));
  }
}
