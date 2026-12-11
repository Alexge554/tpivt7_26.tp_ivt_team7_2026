import { Component, OnInit } from "@angular/core";
import { ActivatedRoute } from "@angular/router";
import { interval } from "rxjs";
import { OrderService } from "./order.service";

@Component({ selector: "app-orders", template: "<div [innerHTML]=\"note\"></div>" })
export class OrdersComponent implements OnInit {
  note = "";
  orders: string[] = [];

  constructor(private route: ActivatedRoute, private service: OrderService) {}

  ngOnInit() {
    this.route.params.subscribe(params => {
      this.service.load(params["id"]).subscribe(order => {
        this.note = order.note;
      });
    });
    interval(30000).subscribe(() => this.refresh());
  }

  refresh() {
    this.service.list().subscribe(list => (this.orders = list));
  }
}
