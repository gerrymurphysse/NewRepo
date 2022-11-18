using System;
using System.Collections.Generic;
using System.Linq;

namespace CondorCCGUI
{
  public class ProcessedEvents
  {
    public List<ProcessedEvent> events { get; set; }

    public bool Processed(ProcessedEvent ev) => this.events.Any<ProcessedEvent>((Func<ProcessedEvent, bool>) (x => x.AlertTime == ev.AlertTime && x.TransTime == ev.TransTime && x.EventID == ev.EventID && x.AlarmState == ev.AlarmState));

    public void Add(ProcessedEvent ev)
    {
      if (!this.events.Any<ProcessedEvent>((Func<ProcessedEvent, bool>) (x => x.AlertTime == ev.AlertTime)))
        this.events.Clear();
      this.events.Add(ev);
    }

    public DateTime GetAlertTime()
    {
      DateTime dateTime = DateTime.MinValue;
      if (this.events.Count > 0)
        dateTime = this.events[0].AlertTime;
      return dateTime;
    }
  }
}
