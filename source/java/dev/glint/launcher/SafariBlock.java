package dev.glint.launcher;

import java.util.*;

/**
 * Prevent Cross-Site Tracking: requests a page makes to well-known advertising and tracking companies are refused when
 * they come from another site's page. The company's own site still works (visiting facebook.com loads facebook.net).
 */
final class SafariBlock {
  private SafariBlock(){}
  static final HashSet<String> TRACKERS=new HashSet<>(Arrays.asList(
    "doubleclick.net","googlesyndication.com","googleadservices.com","google-analytics.com","adservice.google.com","pagead2.googlesyndication.com",
    "connect.facebook.net","scorecardresearch.com","quantserve.com","quantcount.com","criteo.com","criteo.net","taboola.com","outbrain.com",
    "adnxs.com","rubiconproject.com","pubmatic.com","openx.net","casalemedia.com","amazon-adsystem.com","adsrvr.org","moatads.com",
    "hotjar.com","hotjar.io","bat.bing.com","ads.linkedin.com","px.ads.linkedin.com","analytics.tiktok.com","ads-twitter.com","analytics.twitter.com",
    "teads.tv","sharethrough.com","33across.com","smartadserver.com","media.net","yieldmo.com","indexww.com","bidswitch.net","demdex.net",
    "everesttech.net","krxd.net","bluekai.com","exelator.com","agkn.com","tapad.com","rlcdn.com","adform.net","serving-sys.com","zemanta.com",
    "mathtag.com","lijit.com","sonobi.com","gumgum.com","trustarc.com","chartbeat.net","newrelic.com","nr-data.net","fullstory.com","mouseflow.com",
    "clarity.ms","cdn.mxpnl.com","api-js.mixpanel.com","segment.io","quantcast.com","advertising.com","adsafeprotected.com","imrworldwide.com"));

  static boolean tracker(String host){
    if(host==null)return false;host=host.toLowerCase(Locale.ROOT);
    for(String h=host;h.indexOf('.')>0;h=h.substring(h.indexOf('.')+1))if(TRACKERS.contains(h))return true;
    return false;
  }
  /** example.co.uk → example.co.uk, www.news.example.com → example.com (close enough to tell sites apart). */
  static String site(String host){
    if(host==null)return "";String[] p=host.toLowerCase(Locale.ROOT).split("\\.");int n=p.length;if(n<=2)return host;
    boolean shortSecond=p[n-2].length()<=3&&p[n-1].length()==2;   // co.uk, com.au
    return shortSecond&&n>=3?p[n-3]+"."+p[n-2]+"."+p[n-1]:p[n-2]+"."+p[n-1];
  }
  static boolean block(String requestHost,String pageHost){
    if(!tracker(requestHost))return false;
    return pageHost==null||pageHost.isEmpty()||!site(requestHost).equals(site(pageHost));
  }
}
