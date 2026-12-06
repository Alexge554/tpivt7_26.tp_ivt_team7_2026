import { Component, OnInit } from '@angular/core';
import { interval } from 'rxjs';

@Component({
  selector: 'app-ticker',
  template: '<span>{{ counter }}</span>',
})
export class TickerComponent implements OnInit {
  counter = 0;

  ngOnInit() {
    interval(1000).subscribe(n => this.counter = n);
  }
}
